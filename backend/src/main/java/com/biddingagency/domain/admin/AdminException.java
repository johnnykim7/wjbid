package com.biddingagency.domain.admin;

import java.util.Map;

public class AdminException extends RuntimeException {

    private final AdminError error;
    private final transient Map<String, Object> details;

    public AdminException(AdminError error) {
        this(error, Map.of());
    }

    public AdminException(AdminError error, Map<String, Object> details) {
        super(error.message());
        this.error = error;
        this.details = details;
    }

    public static AdminException menuForbidden(AdminMenu menu) {
        return new AdminException(AdminError.ADMIN_MENU_FORBIDDEN, Map.of("menu", menu.name()));
    }

    public AdminError getError() {
        return error;
    }

    public Map<String, Object> getDetails() {
        return details;
    }
}
