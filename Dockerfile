FROM rcktsci/java-tooling:25 AS jdk-sources

# Source bundles of every supported JDK LTS (Adoptium Temurin, pinned versions). Only share/classes
# trees are repacked into one source zip per release.
RUN set -eux; \
    mkdir -p /jdk-sources /tmp/jdk-sources; \
    for item in \
        "8|https://github.com/adoptium/temurin8-binaries/releases/download/jdk8u514-b01/OpenJDK8U-jdk-sources_8u514b01.tar.gz" \
        "11|https://github.com/adoptium/temurin11-binaries/releases/download/jdk-11.0.33.1%2B1/OpenJDK11U-jdk-sources_11.0.33.1_1.tar.gz" \
        "17|https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk-sources_17.0.21.1_2.tar.gz" \
        "21|https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk-sources_21.0.13.1_2.tar.gz" \
        "25|https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jdk-sources_25.0.5.1_2.tar.gz" \
    ; do \
        version="${item%%|*}"; \
        url="${item#*|}"; \
        dir="/tmp/jdk-sources/$version"; \
        mkdir -p "$dir/src" "$dir/stage"; \
        curl -fsSL --retry 3 "$url" | tar -xz -C "$dir/src"; \
        find "$dir/src" -type d -path '*/share/classes' | while IFS= read -r classes; do \
            cp -r "$classes"/. "$dir/stage/"; \
        done; \
        (cd "$dir/stage" && jar --create --no-manifest --file "/jdk-sources/$version.zip" .); \
        rm -rf "$dir"; \
    done; \
    rm -rf /tmp/jdk-sources; \
    ls -la /jdk-sources

FROM rcktsci/java-tooling:25

WORKDIR /app
COPY --from=jdk-sources /jdk-sources /jdk-sources
COPY target/*.jar application.jar

ENV JDK_SOURCES_DIR=/jdk-sources

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "application.jar"]
