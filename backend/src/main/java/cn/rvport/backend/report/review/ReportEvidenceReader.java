package cn.rvport.backend.report.review;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** 随任务打包的纯 JDK 只读适配器。只接受本批 registry 登记的 ref，不接受文件路径。 */
public final class ReportEvidenceReader {
    private ReportEvidenceReader() { }
    public static void main(String[] args) throws Exception {
        Path input=Path.of(ReportEvidenceReader.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
        try {System.out.print(read(input,args));}
        catch(IOException failure) {System.out.print("{\"errorCode\":\"REPORT_AI_READER_INPUT_INVALID\",\"retryable\":false}\n");}
    }
    public static String read(Path input,String... args) throws IOException {
        if(args.length<1 || args.length>4 || !args[0].matches("[a-z]+:[a-zA-Z0-9_-]{1,128}"))throw invalid();
        Properties registry=new Properties();
        Path registryFile=safe(input,"registry.properties");
        try(var stream=Files.newInputStream(registryFile)){registry.load(stream);}
        String entry=registry.getProperty(args[0]);if(entry==null)throw invalid();
        String[] fields=entry.split("\\|",-1);if(fields.length!=7)throw invalid();
        try {
            Path workspace=input.toAbsolutePath().getParent();
            Path file=safe(workspace,new String(Base64.getUrlDecoder().decode(fields[0]),StandardCharsets.UTF_8));
            long total=Long.parseLong(fields[1]);int max=Integer.parseInt(fields[4]);
            if(total<0 || max<4096 || max>65536 || !Set.of("EVIDENCE","ANALYSIS","SOURCE").contains(fields[3])
                    || !fields[2].matches("[a-f0-9]{64}") || Files.size(file)!=total)throw invalid();
            Path chunks=safe(workspace,new String(Base64.getUrlDecoder().decode(fields[5]),StandardCharsets.UTF_8));
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            if(Files.size(chunks)!=((total+4095)/4096)*32)throw invalid();
            try(var stream=new DigestInputStream(Files.newInputStream(chunks),digest)){stream.transferTo(OutputStream.nullOutputStream());}
            if(!HexFormat.of().formatHex(digest.digest()).equals(fields[6]))throw new IOException("REPORT_AI_INPUT_MODIFIED");
            long offset=args.length>=2?Long.parseLong(args[1]):0;
            int line=args.length>=3?Integer.parseInt(args[2]):0;
            int last=args.length==4?Integer.parseInt(args[3]):line==0?0:Math.addExact(line,499);
            if(offset<0 || offset>total || line<0 || (line>0 && !"SOURCE".equals(fields[3])))throw invalid();
            if(line==0 && last!=0 || last<line || (long)last-line>499)throw invalid();
            // 第三个参数指定起始绝对行；offset 为该行起点之后的字节游标，可继续超长行。
            long start=line>0?lineOffset(file,line,true):0;
            long end=line>0?lineOffset(file,Math.addExact(last,1),false):total;
            long absolute=Math.addExact(start,offset);if(absolute>end)throw invalid();
            // JSON 最坏转义为每字节 6 字符，封装保留 2048 字节；不截断多字节字符。
            int bound=(max-2048)/6;
            byte[] bytes;
            try(var stream=new RandomAccessFile(file.toFile(),"r")) {
                stream.seek(absolute);bytes=new byte[(int)Math.min(bound,end-absolute)];stream.readFully(bytes);
            }
            verifyBlocks(file,chunks,line>0?0:absolute,absolute+bytes.length,total,digest);
            int length=bytes.length;
            if(absolute+length<end && length>0) {
                int lead=length-1;while(lead>=0 && (bytes[lead]&0xC0)==0x80)lead--;
                if(lead<0)throw invalid();int value=bytes[lead]&255;
                int width=value<128?1:value<224?2:value<240?3:4;
                if(lead+width>length)length=lead;
            }
            String content=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes,0,length)).toString();
            long next=Math.addExact(offset,length);boolean more=absolute+length<end;
            return "{\"ref\":"+quote(args[0])+",\"hash\":"+quote(fields[2])+",\"totalBytes\":"+total
                    +",\"offset\":"+offset+",\"absoluteOffset\":"+absolute+",\"startLine\":"+line+",\"endLine\":"+last
                    +",\"nextCursor\":"+(more?Long.toString(next):"null")+",\"hasMore\":"+more
                    +",\"content\":"+quote(content)+"}\n";
        } catch(IllegalArgumentException|ArithmeticException|NoSuchAlgorithmException failure) {throw invalid();}
    }
    private static long lineOffset(Path file,int requested,boolean exact) throws IOException {
        long position=0;int current=1;
        try(var input=new PushbackInputStream(new BufferedInputStream(Files.newInputStream(file)),1)) {
            while(current<requested) {
                int value=input.read();if(value<0){if(exact)throw invalid();return position;}position++;
                if(value=='\r') {
                    int next=input.read();if(next=='\n')position++;else if(next>=0)input.unread(next);current++;
                } else if(value=='\n')current++;
            }
        }
        return position;
    }
    private static void verifyBlocks(Path file,Path chunks,long start,long end,long total,MessageDigest digest) throws IOException {
        try(var data=new RandomAccessFile(file.toFile(),"r");var hashes=new RandomAccessFile(chunks.toFile(),"r")) {
            for(long block=start/4096;block*4096<end;block++) {
                data.seek(block*4096);byte[] bytes=new byte[(int)Math.min(4096,total-block*4096)];data.readFully(bytes);
                hashes.seek(block*32);byte[] expected=new byte[32];hashes.readFully(expected);digest.reset();
                if(!MessageDigest.isEqual(expected,digest.digest(bytes)))throw new IOException("REPORT_AI_INPUT_MODIFIED");
            }
        }
    }
    static Path safe(Path root,String relative) throws IOException {
        Path base=root.toAbsolutePath().normalize(),file=base.resolve(relative).normalize();
        if(!file.startsWith(base) || file.equals(base))throw invalid();
        for(Path part=file;!part.equals(base);part=part.getParent())if(Files.isSymbolicLink(part))throw invalid();
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw invalid();return file;
    }
    static String quote(String value) {
        var output=new StringBuilder("\"");
        for(int i=0;i<value.length();i++) {
            char c=value.charAt(i);
            if(c=='"' || c=='\\')output.append('\\').append(c);
            else if(c<32)output.append(String.format(Locale.ROOT,"\\u%04x",(int)c));else output.append(c);
        }
        return output.append('"').toString();
    }
    private static IOException invalid(){return new IOException("REPORT_AI_READER_INPUT_INVALID");}
}
