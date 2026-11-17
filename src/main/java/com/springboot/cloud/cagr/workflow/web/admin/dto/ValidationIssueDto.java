package com.springboot.cloud.cagr.workflow.web.admin.dto;

public record ValidationIssueDto(String severidad, String regla, String mensaje, String contexto) {
}
