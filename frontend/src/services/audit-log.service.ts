import ApiService from "@/lib/api-service";
import type { AuditLog, AuditLogFilters } from "@/types/audit-log";
import type { PageResponse } from "@/types/common";

/** Date inputs give local time without a zone; the backend only accepts a time with one. */
function toZonedDateTime(localDateTime: string): string {
  return new Date(localDateTime).toISOString();
}

const AuditLogService = {
  getAuditLogs(filters: AuditLogFilters): Promise<PageResponse<AuditLog>> {
    return ApiService.fetchData({
      url: "/admin/audit-logs",
      method: "GET",
      params: {
        ...(filters.entityType && { entityType: filters.entityType }),
        ...(filters.action && { action: filters.action }),
        ...(filters.actorName && { actorName: filters.actorName }),
        ...(filters.createdFrom && { createdFrom: toZonedDateTime(filters.createdFrom) }),
        ...(filters.createdTo && { createdTo: toZonedDateTime(filters.createdTo) }),
        page: filters.page,
        size: filters.size,
      },
    });
  },
};

export default AuditLogService;
