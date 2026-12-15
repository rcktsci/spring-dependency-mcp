package se.rocketscien.mcp.springdependencymcpserver.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactCoordinate;
import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;

class ArtifactCoordinateTest {

    @Test
    void parsesAValidCoordinate() {
        ArtifactCoordinate coordinate = ArtifactCoordinate.parse("org.example:demo-lib:1.2.3");

        assertThat(coordinate.groupId()).isEqualTo("org.example");
        assertThat(coordinate.artifactId()).isEqualTo("demo-lib");
        assertThat(coordinate.version()).isEqualTo("1.2.3");
        assertThat(coordinate.jarFileName()).isEqualTo("demo-lib-1.2.3.jar");
        assertThat(coordinate.sourcesJarFileName()).isEqualTo("demo-lib-1.2.3-sources.jar");
        assertThat(coordinate.relativePath(coordinate.jarFileName()))
                .isEqualTo("org/example/demo-lib/1.2.3/demo-lib-1.2.3.jar");
    }

    @Test
    void trimsSurroundingWhitespace() {
        assertThat(ArtifactCoordinate.parse("  a:b:1  ").toString()).isEqualTo("a:b:1");
    }

    @Test
    void rejectsMissingParts() {
        assertThatThrownBy(() -> ArtifactCoordinate.parse("a:b"))
                .isInstanceOf(ArtifactException.class)
                .hasMessageContaining("groupId:artifactId:version");
        assertThatThrownBy(() -> ArtifactCoordinate.parse(""))
                .isInstanceOf(ArtifactException.class);
        assertThatThrownBy(() -> ArtifactCoordinate.parse(null))
                .isInstanceOf(ArtifactException.class);
    }

    @Test
    void rejectsPathTraversal() {
        assertThatThrownBy(() -> ArtifactCoordinate.parse("a:b:.."))
                .isInstanceOf(ArtifactException.class);
        assertThatThrownBy(() -> ArtifactCoordinate.parse("../x:b:1"))
                .isInstanceOf(ArtifactException.class);
        assertThatThrownBy(() -> ArtifactCoordinate.parse("a:b:1/2"))
                .isInstanceOf(ArtifactException.class);
    }
}
