import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.io.IOException;

public final class VoltVision {
    private static final Pattern NAME = Pattern.compile("[0-9a-fA-F-]{36}\\.(png|jpg|jpeg)", Pattern.CASE_INSENSITIVE);
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("inbox audit");
        Path inbox = Path.of(args[0]).toAbsolutePath().normalize();
        Path audit = Path.of(args[1]).toAbsolutePath().normalize();
        if (inbox.equals(audit)) throw new IllegalArgumentException("Separate directories required");
        Files.createDirectories(inbox);
        Files.createDirectories(audit);
        var executor = Executors.newSingleThreadScheduledExecutor();
        executor.scheduleWithFixedDelay(() -> {
            try (var files = Files.list(inbox)) {
                for (Path p : files.toList()) {
                    try { process(p, audit); }
                    catch (Exception e) { System.err.println("Image processing failed: " + e.getClass().getSimpleName()); }
                }
            } catch (Exception e) { System.err.println("Scan failed"); }
        }, 0, 60, TimeUnit.SECONDS);
    }
    static void process(Path image, Path audit) throws Exception {
        String name = image.getFileName().toString();
        if (!NAME.matcher(name).matches() || !Files.isRegularFile(image, LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.size(image) > 10_000_000) return;
        byte[] data;
        try (var input = Files.newInputStream(image, LinkOption.NOFOLLOW_LINKS)) {
            data = input.readNBytes(10_000_001);
        }
        if (data.length > 10_000_000) return;
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        Path result = audit.resolve(name + "." + hash + ".txt");
        if (Files.exists(result)) return;
        Path copy = Files.createTempFile(audit, "image-", ".img");
        Path output = Files.createTempFile(audit, "ocr-", ".tmp");
        Path record = Files.createTempFile(audit, "audit-", ".tmp");
        Process process = null;
        try {
            Files.write(copy, data);
            process = new ProcessBuilder("tesseract", copy.toString(), "stdout", "--psm", "11")
                .redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(output.toFile()).start();
            if (!process.waitFor(30, TimeUnit.SECONDS)) throw new IOException("OCR timeout");
            if (process.exitValue() != 0) throw new IOException("OCR failed");
            String raw;
            try (var input = Files.newInputStream(output)) {
                raw = new String(input.readNBytes(8192), StandardCharsets.UTF_8);
            }
            Files.writeString(record, "status=REVIEW_REQUIRED\nengine=tesseract-psm11-v1\nsha256=" + hash + "\nraw_ocr:\n" + raw);
            Files.move(record, result, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
            Files.deleteIfExists(copy);
            Files.deleteIfExists(output);
            Files.deleteIfExists(record);
        }
    }
}
