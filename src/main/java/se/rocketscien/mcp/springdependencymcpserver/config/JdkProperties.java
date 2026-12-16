package se.rocketscien.mcp.springdependencymcpserver.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JDK source lookup: preloaded archives for the LTS releases, and where to download the single
 * missing source file when no archive is installed.
 */
@ConfigurationProperties(prefix = "jdk")
public record JdkProperties(String sourcesBaseUrl, String sourcesDir) {
}
