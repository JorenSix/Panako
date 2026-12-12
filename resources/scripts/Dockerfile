FROM eclipse-temurin:25-jdk-noble AS build
WORKDIR /src
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY src/main src/main
COPY resources/defaults resources/defaults
RUN ./gradlew --no-daemon install -PpanakoHome=/opt/panako

FROM eclipse-temurin:11-jre-noble
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg \
    && rm -rf /var/lib/apt/lists/*
COPY --from=build /opt/panako/ /root/.panako/
COPY resources/defaults/panako /usr/local/bin/panako
WORKDIR /root/audio
CMD ["panako", "--help"]
