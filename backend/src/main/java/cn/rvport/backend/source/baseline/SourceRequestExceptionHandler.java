package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.error.ApiErrorResponse;
import cn.rvport.backend.common.web.TraceIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Map;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes={SourceWorkspaceController.class,SourceManualRepairController.class,SourceCommitFilesController.class,SourceBaselineController.class,SourceAnalysisChainController.class,SourceCommitDiffController.class})
public class SourceRequestExceptionHandler {
    @ExceptionHandler({HttpMessageNotReadableException.class,org.springframework.web.bind.MethodArgumentNotValidException.class,
            org.springframework.web.bind.MissingRequestHeaderException.class,org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiErrorResponse> invalid(HttpServletRequest request) {
        return ResponseEntity.badRequest().body(new ApiErrorResponse("SOURCE_REQUEST_INVALID","源码管理请求不正确，请检查字段、类型和幂等键",
                Map.of("messageEn","Invalid source management request; check fields, types and idempotency key"),TraceIdFilter.currentTraceId(request),Instant.now()));
    }
    @ExceptionHandler(java.io.IOException.class)
    public ResponseEntity<ApiErrorResponse> unavailable(HttpServletRequest request) {
        return ResponseEntity.status(409).body(new ApiErrorResponse("SOURCE_CONTEXT_UNAVAILABLE","固定源码不可读取，请检查本地源码对象后重试",
                Map.of("messageEn","The fixed source is unavailable; check the local source objects and retry"),TraceIdFilter.currentTraceId(request),Instant.now()));
    }
}
