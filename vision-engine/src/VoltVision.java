import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

public final class VoltVision {
    static final int MAX_IMAGE_BYTES = 10_000_000;
    private static final int MAX_IMAGE_SIDE = 12_000;
    private static final long MAX_IMAGE_PIXELS = 20_000_000L;
    private static final Pattern NAME = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\.(png|jpg|jpeg)", Pattern.CASE_INSENSITIVE);
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("inbox audit");
        Path inbox = Path.of(args[0]).toAbsolutePath().normalize();
        Path audit = Path.of(args[1]).toAbsolutePath().normalize();
        if (inbox.equals(audit)) throw new IllegalArgumentException("Separate directories required");
        Files.createDirectories(inbox);
        Files.createDirectories(audit);
        if (inbox.toRealPath().equals(audit.toRealPath())) throw new IllegalArgumentException("Separate real directories required");
        var executor = Executors.newSingleThreadScheduledExecutor();
        executor.scheduleWithFixedDelay(() -> {
            try (var files = Files.list(inbox)) {
                for (var iterator = files.iterator(); iterator.hasNext();) {
                    Path p = iterator.next();
                    try { process(p, audit); }
                    catch (Exception e) { System.err.println("Image processing failed: " + e.getClass().getSimpleName()); }
                }
            } catch (Exception e) { System.err.println("Scan failed"); }
        }, 0, 60, TimeUnit.SECONDS);
    }
    static boolean process(Path image, Path audit) throws Exception {
        String name = image.getFileName().toString();
        if (!NAME.matcher(name).matches() || !Files.isRegularFile(image, LinkOption.NOFOLLOW_LINKS)) return false;
        if (Files.size(image) > MAX_IMAGE_BYTES) return false;
        byte[] data;
        try (var input = Files.newInputStream(image, LinkOption.NOFOLLOW_LINKS)) {
            data = input.readNBytes(MAX_IMAGE_BYTES + 1);
        }
        if (data.length == 0 || data.length > MAX_IMAGE_BYTES) return false;
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        Path result = audit.resolve(name + "." + hash + ".v2.txt");
        if (Files.exists(result)) return true;
        if (!isDecodableImage(data, name)) return false;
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
            Files.writeString(record, "status=REVIEW_REQUIRED\nengine=tesseract-psm11-v2\nsha256=" + hash + "\nraw_ocr:\n" + raw);
            Files.move(record, result, StandardCopyOption.ATOMIC_MOVE);
            return true;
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

    private static boolean isDecodableImage(byte[] data, String name) {
        String expected = name.toLowerCase(Locale.ROOT).endsWith(".png") ? "png" : "jpeg";
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return false;
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                if (!expected.equalsIgnoreCase(reader.getFormatName())) return false;
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width > MAX_IMAGE_SIDE || height > MAX_IMAGE_SIDE
                    || (long) width * height > MAX_IMAGE_PIXELS) return false;

                // Some decoders recover a partial image and emit a warning instead of throwing.
                boolean[] warned = {false};
                reader.addIIOReadWarningListener((source, warning) -> warned[0] = true);
                var decoded = reader.read(0);
                if (decoded == null) return false;
                decoded.flush();
                return !warned[0];
            } finally {
                reader.dispose();
            }
        } catch (IOException invalidImage) {
            return false;
        }
    }

}
