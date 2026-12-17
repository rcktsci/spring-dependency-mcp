package se.rocketscien.mcp.springdependencymcpserver.tools;

import org.springframework.stereotype.Service;

import se.rocketscien.mcp.springdependencymcpserver.analysis.Texts;
import se.rocketscien.mcp.springdependencymcpserver.config.DependencyProperties;

/** Keeps a rendered tool answer under the configured character limit, marking any cut. */
@Service
public class ResponseLimiter {

    private final int maxChars;

    public ResponseLimiter(DependencyProperties properties) {
        this.maxChars = properties.limits().maxResponseChars();
    }

    public String fit(String text) {
        return Texts.truncate(text, maxChars);
    }
}
