package cn.rvport.backend.codexprovider;

/** 字节数是解码后有效 UTF-8 的计量；不包含合并输出的流标签。 */
public record OutputCapture(long observedBytes, long retainedBytes, long droppedBytes,
                            boolean truncated, boolean captureComplete) { }
