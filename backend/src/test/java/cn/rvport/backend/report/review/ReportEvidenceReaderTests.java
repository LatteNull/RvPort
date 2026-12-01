package cn.rvport.backend.report.review;

import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportEvidenceReaderTests {
    @TempDir Path root;
    final ObjectMapper mapper=new ObjectMapper();
    Path input() throws Exception {return Files.createDirectories(root.resolve("input"));}
    void register(String relative,String ref,String kind,int bound) throws Exception {
        var properties=new Properties();byte[] bytes=Files.readAllBytes(root.resolve(relative));
        var chunks=new java.io.ByteArrayOutputStream();for(int start=0;start<bytes.length;start+=4096)
            chunks.write(HexFormat.of().parseHex(SourceSelection.hash(Arrays.copyOfRange(bytes,start,Math.min(bytes.length,start+4096)))));
        Files.write(root.resolve("chunks"),chunks.toByteArray());
        properties.setProperty(ref,Base64.getUrlEncoder().encodeToString(relative.getBytes(StandardCharsets.UTF_8))+"|"+bytes.length+"|"+SourceSelection.hash(bytes)+"|"+kind+"|"+bound
                +"|"+Base64.getUrlEncoder().encodeToString("chunks".getBytes(StandardCharsets.UTF_8))+"|"+SourceSelection.hash(chunks.toByteArray()));
        try(var output=Files.newOutputStream(input().resolve("registry.properties"))){properties.store(output,"");}
    }
    @Test void pagesLargeUtf8ScalarWithoutLosingBytesAndBoundsEscapedEnvelope() throws Exception {
        String text=mapper.writeValueAsString(Map.of("text","中文😀\u0000\n\"\\".repeat(10000)));
        Files.writeString(root.resolve("evidence.json"),text);register("evidence.json","detail:one","EVIDENCE",4096);
        long cursor=0;var rebuilt=new StringBuilder();int pages=0;
        do {
            String response=ReportEvidenceReader.read(input(),"detail:one",Long.toString(cursor));
            assertThat(response.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(4096);
            var value=mapper.readTree(response);rebuilt.append(value.path("content").asText());pages++;
            assertThat(value.path("hash").asText()).isEqualTo(SourceSelection.hash(text.getBytes(StandardCharsets.UTF_8)));
            assertThat(value.path("totalBytes").asLong()).isEqualTo(text.getBytes(StandardCharsets.UTF_8).length);
            if(!value.path("hasMore").asBoolean()){assertThat(value.path("nextCursor").isNull()).isTrue();break;}
            assertThat(value.path("nextCursor").asLong()).isGreaterThan(cursor);cursor=value.path("nextCursor").asLong();
        }while(pages<10000);
        assertThat(pages).isGreaterThan(2);assertThat(rebuilt.toString()).isEqualTo(text);
    }
    @Test void servesAbsoluteSourceLinesWithCrLfCrAndEmptyLastLine() throws Exception {
        Files.writeString(root.resolve("a.c"),"first\r\n第二行\rthird\nfourth\r");register("a.c","source:file","SOURCE",65536);
        assertThat(mapper.readTree(ReportEvidenceReader.read(input(),"source:file","0","2")).path("content").asText()).startsWith("第二行");
        assertThat(mapper.readTree(ReportEvidenceReader.read(input(),"source:file","0","3")).path("content").asText()).startsWith("third");
        assertThat(mapper.readTree(ReportEvidenceReader.read(input(),"source:file","0","2","2")).path("content").asText()).isEqualTo("第二行\r");
        assertThatThrownBy(()->ReportEvidenceReader.read(input(),"source:file","0","1","501")).hasMessage("REPORT_AI_READER_INPUT_INVALID");
        assertThatThrownBy(()->ReportEvidenceReader.read(input(),"source:file","0","2","1")).hasMessage("REPORT_AI_READER_INPUT_INVALID");
        assertThat(mapper.readTree(ReportEvidenceReader.read(input(),"source:file","0","5")).path("content").asText()).isEmpty();
        assertThatThrownBy(()->ReportEvidenceReader.read(input(),"source:file","0","6")).hasMessage("REPORT_AI_READER_INPUT_INVALID");
        assertThatThrownBy(()->ReportEvidenceReader.read(input(),"source:file",Long.toString(Long.MAX_VALUE),"2")).isInstanceOf(java.io.IOException.class);
    }
    @Test void rejectsUnknownCrossBatchPathsMalformedCursorTamperingAndSymlinks() throws Exception {
        Files.writeString(root.resolve("data"),"abc中文");register("data","detail:one","EVIDENCE",65536);
        for(String[] args:List.of(new String[]{},new String[]{"../data"},new String[]{"detail:foreign"},new String[]{"detail:one","-1"},
                new String[]{"detail:one","bad"},new String[]{"detail:one","500"},new String[]{"detail:one","0","-1"},
                new String[]{"detail:one","0","1"},new String[]{"detail:one","0","0","extra"},new String[]{"detail:one","4"}))
            assertThatThrownBy(()->ReportEvidenceReader.read(input(),args)).isInstanceOf(java.io.IOException.class);
        Files.writeString(root.resolve("data"),"xyz中文");
        assertThatThrownBy(()->ReportEvidenceReader.read(input(),"detail:one")).hasMessage("REPORT_AI_INPUT_MODIFIED");
        Files.writeString(root.resolve("data"),"x");
        assertThatThrownBy(()->ReportEvidenceReader.read(input(),"detail:one")).hasMessage("REPORT_AI_READER_INPUT_INVALID");
        Files.delete(root.resolve("data"));Files.createSymbolicLink(root.resolve("data"),root.resolve("input/registry.properties"));
        assertThatThrownBy(()->ReportEvidenceReader.read(input(),"detail:one")).hasMessage("REPORT_AI_READER_INPUT_INVALID");
        assertThatThrownBy(()->ReportEvidenceReader.safe(input(),"../data")).hasMessage("REPORT_AI_READER_INPUT_INVALID");
        assertThatThrownBy(()->ReportEvidenceReader.safe(input(),".")).hasMessage("REPORT_AI_READER_INPUT_INVALID");
        assertThatThrownBy(()->ReportEvidenceReader.safe(input(),"missing")).hasMessage("REPORT_AI_READER_INPUT_INVALID");
    }
    @Test void rejectsInvalidRegistryAndCanReadEmptyObject() throws Exception {
        Files.writeString(root.resolve("empty"),"");register("empty","analysis:run","ANALYSIS",65536);
        assertThat(mapper.readTree(ReportEvidenceReader.read(input(),"analysis:run")).path("hasMore").asBoolean()).isFalse();
        String path=Base64.getUrlEncoder().encodeToString("empty".getBytes(StandardCharsets.UTF_8));String hash=SourceSelection.hash(new byte[0]);
        for(String entry:List.of("bad",path+"|0|bad|ANALYSIS|65536",path+"|-1|"+hash+"|ANALYSIS|65536",
                path+"|0|"+hash+"|ANALYSIS|1",path+"|0|"+hash+"|ANALYSIS|65537",path+"|0|"+hash+"|UNKNOWN|65536",
                "%%%|0|"+hash+"|ANALYSIS|65536")) {
            var p=new Properties();p.setProperty("analysis:run",entry+"|Y2h1bmtz|"+hash);try(var out=Files.newOutputStream(input().resolve("registry.properties"))){p.store(out,"");}
            assertThatThrownBy(()->ReportEvidenceReader.read(input(),"analysis:run")).isInstanceOf(java.io.IOException.class);
        }
        assertThat(ReportEvidenceReader.quote("\"\\\u0000\n😀")).isEqualTo("\"\\\"\\\\\\u0000\\u000a😀\"");
    }
}
