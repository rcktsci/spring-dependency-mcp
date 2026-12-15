package se.rocketscien.mcp.springdependencymcpserver.artifact;

/** A failure the agent should read and act on: bad coordinate, missing artifact, exceeded limit. */
public class ArtifactException extends RuntimeException {

    public ArtifactException(String message) {
        super(message);
    }

    public ArtifactException(String message, Throwable cause) {
        super(message, cause);
    }
}
