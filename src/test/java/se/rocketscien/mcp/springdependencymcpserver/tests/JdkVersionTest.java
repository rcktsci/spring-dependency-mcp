package se.rocketscien.mcp.springdependencymcpserver.tests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import se.rocketscien.mcp.springdependencymcpserver.artifact.ArtifactException;
import se.rocketscien.mcp.springdependencymcpserver.jdk.JdkVersion;

class JdkVersionTest {

    @Test
    void acceptsOnlyLtsVersions() {
        assertThat(JdkVersion.of(8)).isEqualTo(JdkVersion.JDK8);
        assertThat(JdkVersion.of(11)).isEqualTo(JdkVersion.JDK11);
        assertThat(JdkVersion.of(17)).isEqualTo(JdkVersion.JDK17);
        assertThat(JdkVersion.of(21)).isEqualTo(JdkVersion.JDK21);
        assertThat(JdkVersion.of(25)).isEqualTo(JdkVersion.JDK25);

        assertThatThrownBy(() -> JdkVersion.of(9))
                .isInstanceOf(ArtifactException.class)
                .hasMessageContaining("8, 11, 17, 21, 25");
    }

    @Test
    void mapsVersionsToCtSymCodes() {
        assertThat(JdkVersion.JDK8.releaseCode()).isEqualTo('8');
        assertThat(JdkVersion.JDK11.releaseCode()).isEqualTo('B');
        assertThat(JdkVersion.JDK17.releaseCode()).isEqualTo('H');
        assertThat(JdkVersion.JDK21.releaseCode()).isEqualTo('L');
        assertThat(JdkVersion.JDK25.releaseCode()).isEqualTo('P');
    }

    @Test
    void buildsOpenJdkSourceUrls() {
        assertThat(JdkVersion.JDK25.sourceUrl("https://raw.githubusercontent.com/openjdk/", "java.base", "java/util/List.java"))
                .isEqualTo("https://raw.githubusercontent.com/openjdk/jdk/jdk-25-ga/src/java.base/share/classes/java/util/List.java");
        assertThat(JdkVersion.JDK8.sourceUrl("https://raw.githubusercontent.com/openjdk", "java.base", "java/util/List.java"))
                .isEqualTo("https://raw.githubusercontent.com/openjdk/jdk8u/master/jdk/src/share/classes/java/util/List.java");
    }
}
