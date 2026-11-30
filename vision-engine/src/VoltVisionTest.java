import java.nio.file.*;
import java.util.Arrays;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
public class VoltVisionTest {
 public static void main(String[] args) throws Exception {
  Path root=Files.createTempDirectory("vision-test");
  Path audit=Files.createDirectory(root.resolve("audit"));
  Path photo=root.resolve("12345678-1234-1234-1234-123456789abc.png");
  BufferedImage image=new BufferedImage(800,200,BufferedImage.TYPE_INT_RGB);
  Graphics2D g=image.createGraphics();
  g.setColor(Color.WHITE); g.fillRect(0,0,800,200);
  g.setColor(Color.BLACK); g.setFont(new Font("SansSerif",Font.BOLD,100));
  g.drawString("28431",50,130); g.dispose();
  ImageIO.write(image,"png",photo.toFile());
  VoltVision.process(photo,audit);
  Path result;
  try(var entries=Files.list(audit)){result=entries.findFirst().orElseThrow();}
  String report=Files.readString(result);
  if(!report.contains("REVIEW_REQUIRED") || !report.contains("28431")) throw new AssertionError(report);
  VoltVision.process(photo,audit);
  Path jpeg = root.resolve("12345678-1234-1234-1234-123456789abe.jpeg");
  if (!ImageIO.write(image, "jpeg", jpeg.toFile())) throw new AssertionError("JPEG writer unavailable");
  VoltVision.process(jpeg, audit);
  try (var entries = Files.list(audit)) {
   if (entries.count() != 2) throw new AssertionError("Expected one record per valid image");
  }

  Path invalid = root.resolve("12345678-1234-1234-1234-123456789abd.png");
  Files.writeString(invalid, "not an image");
  assertRejected(invalid, audit);

  byte[] png = Files.readAllBytes(photo);
  Files.write(invalid, Arrays.copyOf(png, png.length / 2));
  assertRejected(invalid, audit);

  Files.write(invalid, Files.readAllBytes(jpeg));
  assertRejected(invalid, audit);

  BufferedImage oversized = new BufferedImage(12_001, 1, BufferedImage.TYPE_INT_RGB);
  ImageIO.write(oversized, "png", invalid.toFile());
  oversized.flush();
  assertRejected(invalid, audit);

  Files.write(invalid, new byte[VoltVision.MAX_IMAGE_BYTES + 1]);
  assertRejected(invalid, audit);
  System.out.println("Synthetic PNG and JPEG OCR, duplicate and image validation checks passed");
 }

 private static void assertRejected(Path image, Path audit) throws Exception {
  if (VoltVision.process(image, audit)) throw new AssertionError("Invalid image was accepted");
  try (var entries = Files.list(audit)) {
   if (entries.count() != 2) throw new AssertionError("Unexpected audit record for invalid image");
  }
 }
}
