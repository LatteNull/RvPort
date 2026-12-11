package cn.rvport.backend.source.validation;

/** 读取事实与是否允许新建分开；编辑期间仍能显示先前发布版本。 */
public record ValidationSourceContext(@com.fasterxml.jackson.annotation.JsonUnwrapped ValidationSourceSnapshot source, boolean baselineConfirmationRequired,
        boolean canBuild, String reasonCode, String message, String messageEn) {
    public void requireBuild() {
        if (!canBuild) throw ValidationSourceErrors.error(reasonCode, message, messageEn);
    }
}
