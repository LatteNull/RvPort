package cn.rvport.backend.codexprovider;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

/** 两个 pipe 独立保留头尾。锁内分配序号只描述读取顺序，不推测 OS 写入顺序。 */
final class BoundedProcessOutput {
    private static final int HEAD = 16 * 1024;
    private static final int TAIL = 48 * 1024;
    private static final int FRAGMENTS = 4096;
    private record Chunk(long sequence, String label, String text) { }
    private static final class Stream {
        final Deque<Chunk> head = new ArrayDeque<>();
        final Deque<Chunk> tail = new ArrayDeque<>();
        long observed;
        int headBytes;
        int tailBytes;
        boolean headClosed;
        boolean complete;
    }
    private final Stream stdout = new Stream();
    private final Stream stderr = new Stream();
    private long sequence;

    synchronized void append(String label, String text) {
        if (text.isEmpty()) return;
        Stream stream = stream(label);
        int bytes = bytes(text);
        stream.observed = stream.observed > Long.MAX_VALUE - bytes ? Long.MAX_VALUE : stream.observed + bytes;
        long next = ++sequence;
        if (!stream.headClosed) {
            String prefix = prefix(text, HEAD - stream.headBytes);
            add(stream.head, new Chunk(next, label, prefix));
            stream.headBytes += bytes(prefix);
            text = text.substring(prefix.length());
            stream.headClosed = !text.isEmpty() || stream.headBytes == HEAD;
        }
        add(stream.tail, new Chunk(next, label, text));
        stream.tailBytes += bytes(text);
        while (stream.tailBytes > TAIL) {
            Chunk first = stream.tail.removeFirst();
            int remove = stream.tailBytes - TAIL;
            String suffix = suffix(first.text(), Math.max(0, bytes(first.text()) - remove));
            stream.tailBytes -= bytes(first.text()) - bytes(suffix);
            if (!suffix.isEmpty()) stream.tail.addFirst(new Chunk(first.sequence(), label, suffix));
        }
        // 碎片过多时淘汰靠近中段的旧片段；不允许短字节写入制造无界对象。
        while (fragments() > FRAGMENTS) {
            Stream largest = stdout.head.size() + stdout.tail.size() >= stderr.head.size() + stderr.tail.size() ? stdout : stderr;
            if (!largest.tail.isEmpty()) largest.tailBytes -= bytes(largest.tail.removeFirst().text());
            else largest.headBytes -= bytes(largest.head.removeLast().text());
        }
    }

    private void add(Deque<Chunk> chunks, Chunk chunk) {
        if (chunk.text().isEmpty()) return;
        Chunk last = chunks.peekLast();
        if (last != null && last.sequence() == chunk.sequence() - 1) {
            chunks.removeLast();
            chunks.addLast(new Chunk(chunk.sequence(), chunk.label(), last.text() + chunk.text()));
        } else chunks.addLast(chunk);
    }
    synchronized void complete(String label) { stream(label).complete = true; }
    synchronized int fragments() { return stdout.head.size() + stdout.tail.size() + stderr.head.size() + stderr.tail.size(); }
    synchronized OutputCapture capture(String label) {
        Stream stream = stream(label);
        long retained = stream.headBytes + stream.tailBytes;
        return new OutputCapture(stream.observed, retained, stream.observed - retained, stream.observed > retained, stream.complete);
    }
    synchronized String text(String label) {
        Stream stream = stream(label);
        StringBuilder result = new StringBuilder();
        stream.head.forEach(chunk -> result.append(chunk.text()));
        stream.tail.forEach(chunk -> result.append(chunk.text()));
        return result.toString();
    }
    synchronized String mergedOutput() {
        List<Chunk> all = new ArrayList<>();
        all.addAll(stdout.head); all.addAll(stdout.tail); all.addAll(stderr.head); all.addAll(stderr.tail);
        all.sort(Comparator.comparingLong(Chunk::sequence));
        StringBuilder result = new StringBuilder();
        int remaining = 128 * 1024;
        for (Chunk chunk : all) {
            String value = prefix("[" + chunk.label() + "] " + chunk.text(), remaining);
            result.append(value); remaining -= bytes(value);
        }
        return result.toString();
    }
    private Stream stream(String label) { return "STDOUT".equals(label) ? stdout : stderr; }
    static int bytes(String value) { return value.getBytes(StandardCharsets.UTF_8).length; }
    static String prefix(String text, int limit) {
        int offset = 0, count = 0;
        while (offset < text.length()) {
            int cp = text.codePointAt(offset);
            int size = cp <= 0x7f ? 1 : cp <= 0x7ff ? 2 : cp <= 0xffff ? 3 : 4;
            if (count + size > limit) break;
            count += size; offset += Character.charCount(cp);
        }
        return text.substring(0, offset);
    }
    private static String suffix(String text, int limit) {
        int offset = text.length(), count = 0;
        while (offset > 0) {
            int cp = text.codePointBefore(offset);
            int size = cp <= 0x7f ? 1 : cp <= 0x7ff ? 2 : cp <= 0xffff ? 3 : 4;
            if (count + size > limit) break;
            count += size; offset -= Character.charCount(cp);
        }
        return text.substring(offset);
    }
}
