FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
COPY src/VoltVision.java .
RUN javac -d out VoltVision.java
FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends tesseract-ocr && rm -rf /var/lib/apt/lists/* && useradd -r -u 10001 vision && mkdir -p /data/inbox /data/audit && chown -R vision /data
COPY --from=build /build/out /app
USER 10001
ENTRYPOINT ["java","-Xmx256m","-cp","/app","VoltVision","/data/inbox","/data/audit"]
