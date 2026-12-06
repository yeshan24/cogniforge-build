package com.cogniforge.audit;

/** Every kind of event the audit trail records. The code is what is stored and filtered on. */
public enum AuditEventType {
    LOGIN_SUCCEEDED("auth.login.succeeded"),
    LOGIN_FAILED("auth.login.failed"),
    LOGOUT("auth.logout"),
    LOGOUT_ALL("auth.logout_all"),
    PASSWORD_CHANGED("auth.password.changed"),
    SESSION_REVOKED("auth.session.revoked"),
    USER_INVITED("user.invited"),
    USER_ACTIVATED("user.activated"),
    USER_DEACTIVATED("user.deactivated"),
    ROLE_ASSIGNED("user.role_assigned"),
    CONTROL_CREATED("control.created"),
    CONTROL_CHANGED("control.changed"),
    CONTROL_DELETED("control.deleted"),
    MAPPING_SAVED("mapping.saved"),
    POLICY_SUBMITTED("policy.submitted"),
    POLICY_REVIEWED("policy.reviewed"),
    POLICY_PUBLISHED("policy.published"),
    EVIDENCE_SUBMITTED("evidence.submitted"),
    EVIDENCE_REVIEWED("evidence.reviewed"),
    EVIDENCE_FILE_UPLOADED("evidence.file.uploaded"),
    EVIDENCE_FILE_DOWNLOADED("evidence.file.downloaded"),
    ACTION_CREATED("action.created"),
    ACTION_STATUS_CHANGED("action.status_changed"),
    ASSESSMENT_CREATED("assessment.created"),
    ASSESSMENT_RESULT_RECORDED("assessment.result_recorded"),
    FRAMEWORK_CREATED("framework.created"),
    FRAMEWORK_EDITED("framework.edited"),
    FRAMEWORK_ARCHIVED("framework.archived"),
    FRAMEWORK_IMPORTED("framework.imported"),
    REPORT_GENERATED("report.generated");

    private final String code;

    AuditEventType(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static boolean isCode(String code) {
        for (AuditEventType t : values()) {
            if (t.code.equals(code)) return true;
        }
        return false;
    }
}
