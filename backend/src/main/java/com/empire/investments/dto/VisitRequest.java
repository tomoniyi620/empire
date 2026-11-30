package com.empire.investments.dto;

import lombok.Data;

@Data
public class VisitRequest {
    private String pagePath;
    private String referrer;
    private String sessionId;
}
