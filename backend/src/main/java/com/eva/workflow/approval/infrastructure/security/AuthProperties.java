package com.eva.workflow.approval.infrastructure.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param secureCookies mark the session cookies Secure, so browsers never send them over plain http
 */
@ConfigurationProperties(prefix = "app.auth")
public record AuthProperties(@DefaultValue("true") boolean secureCookies) {
}
