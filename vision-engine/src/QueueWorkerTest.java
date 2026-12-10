import com.sun.net.httpserver.HttpServer;
import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.UUID;
import javax.imageio.ImageIO;

/** Exercises the real worker, OCR and queue against disposable PostgreSQL and a local Storage stub. */
public final class QueueWorkerTest {
    public static void main(String[] args) throws Exception {
        byte[] png = syntheticPng();
        HttpServer storage = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        UUID organization = UUID.randomUUID();
        UUID unit = UUID.randomUUID();
        UUID validPhoto = UUID.randomUUID();
        UUID invalidPhoto = UUID.randomUUID();
        UUID unavailablePhoto = UUID.randomUUID();
        String root = "/storage/v1/object/authenticated/volt-meter-images/";
        String folder = organization + "/" + unit + "/";
        storage.createContext(root + folder + validPhoto + ".png", exchange -> {
            try (exchange) {
                if (!"GET".equals(exchange.getRequestMethod())
                    || !"Bearer test-token".equals(exchange.getRequestHeaders().getFirst("Authorization"))
                    || !"test-key".equals(exchange.getRequestHeaders().getFirst("apikey"))) {
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                exchange.getResponseHeaders().set("Content-Type", "image/png");
                exchange.sendResponseHeaders(200, png.length);
                exchange.getResponseBody().write(png);
            }
        });
        storage.createContext(root + folder + invalidPhoto + ".png", exchange -> {
            try (exchange) {
                byte[] invalid = "not an image".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, invalid.length);
                exchange.getResponseBody().write(invalid);
            }
        });
        storage.createContext(root + folder + unavailablePhoto + ".png", exchange -> {
            try (exchange) { exchange.sendResponseHeaders(503, -1); }
        });
        storage.start();
        URI origin = URI.create("http://127.0.0.1:" + storage.getAddress().getPort());
        try (HttpClient http = HttpClient.newHttpClient();
             Connection db = DriverManager.getConnection("jdbc:postgresql://127.0.0.1:5432/vision_test", "postgres", System.getenv("PGPASSWORD"))) {
            try {
                verify(db, http, origin, organization, unit, validPhoto, "review", "28431");
                verify(db, http, origin, organization, unit, invalidPhoto, "rejected", "reason=invalid_image");
                verify(db, http, origin, organization, unit, unavailablePhoto, "pending", null);
                if (QueueWorker.runOne(db, http, origin, "test-token", "test-key")) {
                    throw new AssertionError("Worker reclaimed a terminal or delayed job");
                }
            } finally {
                try (var cleanup = db.prepareStatement("delete from vision_private.jobs where organization_id = ?")) {
                    cleanup.setObject(1, organization);
                    cleanup.executeUpdate();
                }
            }
        } finally {
            storage.stop(0);
        }
        System.out.println("Worker integration passed: OCR review, terminal rejection, and Storage retry");
    }

    private static void verify(Connection db, HttpClient http, URI origin, UUID organization,
                               UUID unit, UUID photo, String status, String auditText) throws Exception {
        try (var enqueue = db.prepareStatement("""
            insert into vision_private.jobs(organization_id, consumer_unit_id, photo_id, object_path, engine_version)
            values (?, ?, ?, ?, 'tesseract-psm11-v2')
            """)) {
            enqueue.setObject(1, organization);
            enqueue.setObject(2, unit);
            enqueue.setObject(3, photo);
            enqueue.setString(4, organization + "/" + unit + "/" + photo + ".png");
            enqueue.executeUpdate();
        }
        if (!QueueWorker.runOne(db, http, origin, "test-token", "test-key")) {
            throw new AssertionError("Worker did not claim fixture for " + status);
        }
        try (var query = db.prepareStatement("""
            select j.status, j.attempts, j.lease_token, r.raw_ocr
            from vision_private.jobs j left join vision_private.results r on r.job_id = j.id
            where j.photo_id = ?
            """)) {
            query.setObject(1, photo);
            try (var result = query.executeQuery()) {
                if (!result.next() || !status.equals(result.getString("status")) || result.getInt("attempts") != 1
                    || result.getObject("lease_token") != null) throw new AssertionError("Expected queue state " + status);
                String audit = result.getString("raw_ocr");
                if (auditText == null ? audit != null : audit == null || !audit.contains(auditText)) {
                    throw new AssertionError("Unexpected audit result for " + status);
                }
            }
        }
    }

    private static byte[] syntheticPng() throws Exception {
        BufferedImage image = new BufferedImage(800, 200, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, 800, 200);
            graphics.setColor(Color.BLACK);
            graphics.setFont(new Font("SansSerif", Font.BOLD, 100));
            graphics.drawString("28431", 50, 130);
        } finally {
            graphics.dispose();
        }
        try (var output = new ByteArrayOutputStream()) {
            if (!ImageIO.write(image, "png", output)) throw new AssertionError("PNG writer unavailable");
            return output.toByteArray();
        } finally {
            image.flush();
        }
    }
}
