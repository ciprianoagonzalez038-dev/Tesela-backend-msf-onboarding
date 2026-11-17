package com.springboot.cloud.cagr.workflow.web.admin.dto;

import java.util.List;

public record ValidationReportDto(boolean aprobado, List<ValidationIssueDto> errores, List<ValidationIssueDto> warnings) {
}
