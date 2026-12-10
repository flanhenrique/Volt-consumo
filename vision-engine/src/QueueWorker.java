import java.sql.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Pattern;

public final class QueueWorker {
 private static final Pattern OBJECT = Pattern.compile("[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}\\.(png|jpg|jpeg)");
 private static String env(String key) {
  String value=System.getenv(key);
  if(value==null || value.isBlank()) throw new IllegalArgumentException("Missing "+key);
  return value;
 }
 public static void main(String[] args) throws Exception {
  if(!"true".equals(System.getenv("VISION_SHADOW_ENABLED"))) throw new IllegalStateException("Shadow worker disabled");
  URI base=URI.create(env("VISION_STORAGE_URL"));
  if(!"https".equals(base.getScheme()) || base.getHost()==null || base.getUserInfo()!=null || base.getQuery()!=null || base.getFragment()!=null || !(base.getPath().isEmpty() || "/".equals(base.getPath()))) throw new IllegalArgumentException("Invalid storage origin");
  String token=env("VISION_STORAGE_TOKEN");
  String apiKey=env("VISION_STORAGE_API_KEY");
  String jdbc=env("VISION_JDBC_URL");
  String user=env("VISION_DB_USER"), password=env("VISION_DB_PASSWORD");
  HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
  while(!Thread.currentThread().isInterrupted()) {
   boolean worked=false;
   try(Connection c=DriverManager.getConnection(jdbc,user,password)) {
    worked=runOne(c,http,base,token,apiKey);
   } catch(Exception e) { System.err.println("Worker cycle failed: "+e.getClass().getSimpleName()); }
   Thread.sleep(worked?1000:60000);
  }
 }
 static boolean runOne(Connection c,HttpClient http,URI base,String token,String apiKey) throws Exception {
  UUID id,lease,photo,org,unit; String object,version;
  try(Statement s=c.createStatement()) {
   s.setQueryTimeout(15);
   try(ResultSet r=s.executeQuery("select * from vision_private.claim_job()")) {
    if(!r.next()) return false;
    id=r.getObject("id",UUID.class); lease=r.getObject("lease_token",UUID.class);
    photo=r.getObject("photo_id",UUID.class); org=r.getObject("organization_id",UUID.class);
    unit=r.getObject("consumer_unit_id",UUID.class);
    object=r.getString("object_path"); version=r.getString("engine_version");
   }
  }
  Path root=null;
  try {
   if(!"tesseract-psm11-v2".equals(version) || !OBJECT.matcher(object).matches() || !object.startsWith(org+"/"+unit+"/"+photo+".")) throw new IllegalArgumentException("Job metadata mismatch");
   root=Files.createTempDirectory("volt-shadow-");
   Path audit=Files.createDirectory(root.resolve("audit"));
   Path image=root.resolve(photo+object.substring(object.lastIndexOf('.')));
   URI uri=base.resolve("/storage/v1/object/authenticated/volt-meter-images/"+object);
   var request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30)).header("Authorization","Bearer "+token).header("apikey",apiKey).GET().build();
   // Bound response size while receiving, including chunked responses.
   var response=http.sendAsync(request,HttpResponse.BodyHandlers.ofInputStream()).get(35,java.util.concurrent.TimeUnit.SECONDS);
   try(var stream=response.body()) {
    if(response.statusCode()!=200) throw new java.io.IOException("Storage download rejected");
    var future=java.util.concurrent.CompletableFuture.supplyAsync(()->{
     try{return stream.readNBytes(VoltVision.MAX_IMAGE_BYTES + 1);}catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}
    });
    byte[] data;
    try {data=future.get(30,java.util.concurrent.TimeUnit.SECONDS);} finally {future.cancel(true);}
    if (data.length == 0 || data.length > VoltVision.MAX_IMAGE_BYTES) {
     complete(c, id, lease, "status=REJECTED\nreason=invalid_image_size", true);
     return true;
    }
    Files.write(image,data);
   }
   if (!VoltVision.process(image, audit)) {
    complete(c, id, lease, "status=REJECTED\nreason=invalid_image", true);
    return true;
   }
   String raw;
   try(var files=Files.list(audit)) {
    Path result=files.filter(p->p.getFileName().toString().endsWith(".v2.txt")).findFirst().orElseThrow();
    raw=Files.readString(result);
   }
   if(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>32768) throw new java.io.IOException("Audit too large");
   complete(c, id, lease, raw, false);
  } catch(Exception e) {
   try(PreparedStatement p=c.prepareStatement("select vision_private.fail_job(?,?)")){
    p.setQueryTimeout(15);p.setObject(1,id);p.setObject(2,lease);p.execute();
   }
   System.err.println("Job failed: "+e.getClass().getSimpleName());
  } finally {
   if(root!=null) try(var paths=Files.walk(root)) {
    for(Path p:paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
   }
  }
  return true;
 }

 private static void complete(Connection connection, UUID id, UUID lease, String raw, boolean rejected) throws SQLException {
  try (PreparedStatement statement = connection.prepareStatement("select vision_private.complete_job(?,?,?,?)")) {
   statement.setQueryTimeout(15);
   statement.setObject(1, id);
   statement.setObject(2, lease);
   statement.setString(3, raw);
   statement.setBoolean(4, rejected);
   try (ResultSet result = statement.executeQuery()) {
    if (!result.next() || !result.getBoolean(1)) throw new SQLException("Lease expired");
   }
  }
 }
}
