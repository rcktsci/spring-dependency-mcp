package se.rocketscien.mcp.springdependencymcpserver.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * Everything the server may spend resources on is configuration: repository locations, download and
 * decompression limits, response size and timeouts.
 */
@ConfigurationProperties(prefix = "dependency")
public record DependencyProperties(
        String localRepository,
        String cacheDir,
        String repositoryUrl,
        Limits limits
) {

    public record Limits(
            DataSize maxArtifactSize,
            DataSize maxEntrySize,
            DataSize maxTotalUncompressed,
            int maxResponseChars,
            int maxSourceChars,
            int maxJavadocChars,
            Duration connectTimeout,
            Duration readTimeout
    ) {
    }
}
