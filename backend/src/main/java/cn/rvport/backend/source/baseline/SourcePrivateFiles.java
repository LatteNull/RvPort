package cn.rvport.backend.source.baseline;

import java.io.IOException;
import java.nio.file.*;

/** 仅用于调用方刚分配的私有临时目录；不跟随符号链接。 */
final class SourcePrivateFiles {
    private SourcePrivateFiles() { }
    static void remove(Path candidate) throws IOException {
        if(!Files.exists(candidate,LinkOption.NOFOLLOW_LINKS))return;
        Files.walkFileTree(candidate,new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path file,java.nio.file.attribute.BasicFileAttributes attributes) throws IOException {
                Files.delete(file);return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path directory,IOException failure) throws IOException {
                if(failure!=null)throw failure;Files.delete(directory);return FileVisitResult.CONTINUE;
            }
        });
    }
}
