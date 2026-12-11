package cn.rvport.backend.source.validation;

import cn.rvport.backend.common.error.ApiException;
import java.util.Map;
import org.springframework.http.HttpStatus;

public final class ValidationSourceErrors {
    private ValidationSourceErrors() { }
    public static ApiException error(String code, String message, String english) {
        return new ApiException(HttpStatus.CONFLICT, code, message, Map.of("message", message, "messageEn", english));
    }
    public static ApiException incomplete() {
        return error("SOURCE_VALIDATION_PUBLICATION_INCOMPLETE", "修复发布尚未完成，请等待恢复",
                "Repair publication is incomplete; recovery is required");
    }
    public static ApiException superseded() {
        return error("SOURCE_VALIDATION_SUPERSEDED", "验证输入已被新的提交或环境替代",
                "Validation input has been superseded by a new publication or environment");
    }
    public static ApiException unavailable() {
        return error("BUILD_VALIDATION_IDENTITY_UNAVAILABLE", "此构建缺少可信验证身份，请重新构建",
                "This build lacks a trusted validation identity; rebuild it");
    }
}
