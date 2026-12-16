package se.rocketscien.mcp.springdependencymcpserver.testsupport;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.spi.ToolProvider;

import com.sun.net.httpserver.HttpServer;

/**
 * Builds a real Maven repository layout from source fixtures at test time: javac compiles them and
 * jar packages the binary and sources jars. Deterministic and offline - no Testcontainers, no
 * network, no checked-in binaries.
 */
public final class FixtureRepository {

    public static final String COORDINATE = "demo:widget:1.0.0";
    public static final String GROUP = "demo";
    public static final String ARTIFACT = "widget";
    public static final String VERSION = "1.0.0";

    public static final String WIDGET_SOURCE = """
            package demo;

            import java.util.List;
            import java.util.Map;

            /**
             * A widget used by the tests.
             *
             * @param <T> the comparable value type
             */
            public class Widget<T extends Comparable<T>> {

                /** The name of the widget. */
                private final String name;

                /** How many times the widget was used. */
                protected int uses;

                /** Tags attached to the widget. */
                private final List<String> tags = List.of();

                public Widget(String name) {
                    this.name = name;
                }

                /**
                 * Creates a named widget.
                 *
                 * @param name the name
                 * @param uses initial use count
                 */
                public Widget(String name, int uses) {
                    this.name = name;
                    this.uses = uses;
                }

                /**
                 * Renders the widget.
                 *
                 * @param prefix text before the name
                 * @return the rendered text
                 */
                public String render(String prefix) {
                    return prefix + name.repeat(uses);
                }

                /** Renders without a prefix. */
                public String render() {
                    return render("");
                }

                /** Prints the widget and returns the printed length. */
                public int print() {
                    String rendered = render("> ");
                    System.out.println(rendered);
                    return rendered.length();
                }

                /** Parses an int, returning -1 on failure. */
                public int parse(String value) {
                    try {
                        return Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        return -1;
                    }
                }

                /** Counts the given values. */
                public int count(List<String> values) {
                    return values.size() + uses;
                }

                /** Reads a mapping. */
                public Integer lookup(Map<String, Integer> mapping) {
                    return mapping.get(name);
                }

                /** A nested helper. */
                public static final class Helper {

                    /** Doubles a value. */
                    public int twice(int value) {
                        return value * 2;
                    }
                }

                /** A nested mode. */
                public enum Mode {
                    ON, OFF
                }
            }
            """;

    public static final String POINT_SOURCE = """
            package demo;

            /** A point in a plane. */
            public record Point(int x, int y) {

                /** Adds another point. */
                public Point plus(Point other) {
                    return new Point(x + other.x(), y + other.y());
                }
            }
            """;

    public static final String JDK_LIST_21_SOURCE = """
            package java.util;

            /** Preloaded JDK 21 List fixture. */
            public interface List<E> {

                /** Returns the size. */
                int size();
            }
            """;

    public static final String JDK_LIST_11_SOURCE = """
            package java.util;

            /** Downloaded JDK 11 List fixture. */
            public interface List<E> {

                /** Returns the size. */
                int size();
            }
            """;

    private static Path root;
    private static final String JDK_11_LIST_PATH =
            "/jdk/jdk-11-ga/src/java.base/share/classes/java/util/List.java";
    private static String jdkSourcesBaseUrl;

    private FixtureRepository() {
    }

    public static synchronized Path repository() {
        buildOnce();
        return root.resolve("repository");
    }

    public static synchronized Path cache() {
        buildOnce();
        return root.resolve("cache");
    }

    public static synchronized Path classes() {
        buildOnce();
        return root.resolve("work/classes");
    }

    public static synchronized Path sources() {
        buildOnce();
        return root.resolve("work/src");
    }

    /** A directory with preloaded JDK source archives; 21.zip holds a List fixture. */
    public static synchronized Path jdkSourcesDir() {
        buildOnce();
        return root.resolve("jdk-sources");
    }

    /** Base URL of the local OpenJDK sources stub: serves only JDK 11 List, 404 otherwise. */
    public static synchronized String jdkSourcesBaseUrl() {
        buildOnce();
        return jdkSourcesBaseUrl;
    }

    private static void buildOnce() {
        if (root != null) {
            return;
        }
        try {
            root = Path.of("target", "test-fixtures");
            deleteRecursively(root);

            Path work = root.resolve("work");
            Path sourceDir = work.resolve("src");
            Path classesDir = work.resolve("classes");
            Files.createDirectories(sourceDir.resolve("demo"));
            Files.createDirectories(classesDir);
            Path widget = sourceDir.resolve("demo/Widget.java");
            Path point = sourceDir.resolve("demo/Point.java");
            Files.writeString(widget, WIDGET_SOURCE);
            Files.writeString(point, POINT_SOURCE);

            runTool("javac", "-d", classesDir.toString(), widget.toString(), point.toString());

            Path artifactDir = root.resolve("repository/demo/widget/" + VERSION);
            Files.createDirectories(artifactDir);
            runTool("jar", "--create", "--file", artifactDir.resolve("widget-" + VERSION + ".jar").toString(),
                    "-C", classesDir.toString(), ".");
            runTool("jar", "--create", "--file",
                    artifactDir.resolve("widget-" + VERSION + "-sources.jar").toString(),
                    "-C", sourceDir.toString(), ".");

            Path binaryOnlyDir = root.resolve("repository/demo/binary-only/1.0.0");
            Files.createDirectories(binaryOnlyDir);
            runTool("jar", "--create", "--file", binaryOnlyDir.resolve("binary-only-1.0.0.jar").toString(),
                    "-C", classesDir.toString(), ".");

            buildJdkSourcesFixtures();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot build the fixture repository", e);
        }
    }

    private static void buildJdkSourcesFixtures() throws IOException {
        Path sourcesDir = root.resolve("jdk-sources");
        Files.createDirectories(sourcesDir);
        Path staging = root.resolve("work/jdk21-src");
        Path listSource = staging.resolve("java.base/java/util/List.java");
        Files.createDirectories(listSource.getParent());
        Files.writeString(listSource, JDK_LIST_21_SOURCE);
        runTool("jar", "--create", "--file", sourcesDir.resolve("21.zip").toString(),
                "-C", staging.toString(), ".");

        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            if (exchange.getRequestURI().getPath().equals(JDK_11_LIST_PATH)) {
                byte[] body = JDK_LIST_11_SOURCE.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream response = exchange.getResponseBody()) {
                    response.write(body);
                }
            } else {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
            }
        });
        server.start();
        jdkSourcesBaseUrl = "http://localhost:" + server.getAddress().getPort();
    }

    private static void runTool(String name, String... args) {
        ToolProvider tool = ToolProvider.findFirst(name)
                .orElseThrow(() -> new IllegalStateException("JDK tool '" + name + "' is not available"));
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int exit = tool.run(new PrintWriter(out), new PrintWriter(err), args);
        if (exit != 0) {
            throw new IllegalStateException(name + " failed with exit " + exit + "\n" + out + "\n" + err);
        }
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        try (var walk = Files.walk(path)) {
            for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(entry);
            }
        }
    }
}
