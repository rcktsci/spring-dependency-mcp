FROM eclipse-temurin:8-jdk AS jdk8
FROM eclipse-temurin:11-jdk AS jdk11
FROM eclipse-temurin:17-jdk AS jdk17
FROM eclipse-temurin:21-jdk AS jdk21
FROM eclipse-temurin:25-jdk AS jdk25

FROM rcktsci/java-tooling:25

WORKDIR /app
# Source archives of every supported JDK LTS: the tool never needs GitHub at runtime in the image.
COPY --from=jdk8 /opt/java/openjdk/src.zip /jdk-sources/8.zip
COPY --from=jdk11 /opt/java/openjdk/lib/src.zip /jdk-sources/11.zip
COPY --from=jdk17 /opt/java/openjdk/lib/src.zip /jdk-sources/17.zip
COPY --from=jdk21 /opt/java/openjdk/lib/src.zip /jdk-sources/21.zip
COPY --from=jdk25 /opt/java/openjdk/lib/src.zip /jdk-sources/25.zip
COPY target/*.jar application.jar

ENV JDK_SOURCES_DIR=/jdk-sources

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "application.jar"]
