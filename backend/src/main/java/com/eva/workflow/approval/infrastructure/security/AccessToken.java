package com.eva.workflow.approval.infrastructure.security;

import com.eva.workflow.approval.application.auth.AuthenticatedEmployee;

/** What a correctly signed access token says. Whether its session is still open is for the caller to check. */
public record AccessToken(AuthenticatedEmployee employee, int sessionVersion) {
}
