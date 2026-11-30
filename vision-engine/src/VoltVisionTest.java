import java.nio.file.*;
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
  Path invalid=root.resolve("12345678-1234-1234-1234-123456789abd.png");
  Files.writeString(invalid,"not an image");
  VoltVision.process(invalid,audit);
  try(var entries=Files.list(audit)){if(entries.count()!=1) throw new AssertionError("Unexpected audit files");}
  System.out.println("Synthetic OCR, invalid image and duplicate checks passed");
 }
}
