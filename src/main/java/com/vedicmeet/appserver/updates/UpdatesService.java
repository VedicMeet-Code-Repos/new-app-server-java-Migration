package com.vedicmeet.appserver.updates;

import com.vedicmeet.appserver.cache.CacheService;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.LinkOption;
import java.io.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;

/**
 * Port of the manifest read path in Node modules/app-updates.js (+ BundleStorage).
 *
 * GET /updates/manifest.json:
 *   - cacheKey app:manifest:{platform}, 1h TTL
 *   - read update-bundles/manifest.json (local FS by default; S3 optional)
 *   - applyCdnUrlsToManifest: if a CDN base is configured, rewrite the two bundle URLs
 *   - return the manifest object as-is (NOT wrapped in the ApiResponse envelope)
 *   - missing/empty manifest -> explicit HTTP 404 rejection; valid JSON null stays HTTP 200
 *
 * Default backend is local disk (Node: process.cwd()/update-bundles). The optional S3
 * backend (BUNDLE_USE_S3=true, plus explicit AWS access/secret keys) reads the manifest
 * from `${BUNDLE_S3_PREFIX}/manifest.json` via the AWS SDK v2 and, mirroring Node
 * bundle-storage.js, falls back to local disk on any S3 error rather than throwing.
 */
@Service
public class UpdatesService {

    private final CacheService cache;
    private final String bundlesDir;
    private final String cdnBaseUrl;   // BUNDLE_CDN_BASE_URL (null/empty = none)
    private final boolean useS3;       // BUNDLE_USE_S3
    private final String s3Prefix;     // BUNDLE_S3_PREFIX (Node default 'Vedic_Meet/ota-bundles')
    private final String bucket;       // AWS_S3_BUCKET
    private final String region;       // AWS_REGION
    private final String accessKey;    // S3 path requires explicit creds, mirroring Node useS3()
    private final String secretKey;

    private volatile S3Client s3;

    public UpdatesService(CacheService cache,
                          @Value("${vedicmeet.bundles.dir:update-bundles}") String bundlesDir,
                          @Value("${BUNDLE_CDN_BASE_URL:}") String cdnBaseUrl,
                          @Value("${BUNDLE_USE_S3:false}") boolean useS3,
                          @Value("${vedicmeet.bundles.s3-prefix:Vedic_Meet/ota-bundles}") String s3Prefix,
                          @Value("${vedicmeet.aws.bucket:}") String bucket,
                          @Value("${vedicmeet.aws.region:}") String region,
                          @Value("${vedicmeet.aws.access-key:}") String accessKey,
                          @Value("${vedicmeet.aws.secret-key:}") String secretKey) {
        this.cache = cache;
        this.bundlesDir = bundlesDir;
        this.cdnBaseUrl = cdnBaseUrl;
        this.useS3 = useS3;
        this.s3Prefix = s3Prefix;
        this.bucket = bucket;
        this.region = region;
        this.accessKey = accessKey;
        this.secretKey = secretKey;
    }

    /** Returns source JSON, including valid JSON null; absent/empty storage is a distinct 404. */
    public Object getManifest(String platformParam) {
        String platform = (platformParam == null || platformParam.isEmpty()) ? "all" : platformParam;
        String cacheKey = "app:manifest:" + platform;

        Object cached = cache.get(cacheKey, Object.class);
        if (truthy(cached)) {
            return cached;
        }

        String manifestRaw = readText("manifest.json");
        if (manifestRaw == null || manifestRaw.isEmpty()) {
            throw new UpdatesOperationsService.Rejected(404,"Manifest file not found. Please upload bundles first.");
        }

        Object parsed = parse(manifestRaw);
        Object manifest = parsed;
        if(parsed instanceof Map<?,?> map){Document copy=new Document();map.forEach((k,v)->copy.put(String.valueOf(k),v));applyCdnUrls(copy);manifest=copy;}
        else if(parsed instanceof List<?> list){Document copy=new Document();for(int n=0;n<list.size();n++)copy.put(String.valueOf(n),list.get(n));applyCdnUrls(copy);manifest=copy;}

        cache.set(cacheKey, manifest, 60 * 60); // 1 hour, as in Node
        return manifest;
    }

    /** Mirrors Node useS3(): BUNDLE_USE_S3 AND explicit access+secret keys (plus bucket/region) present. */
    private boolean s3Enabled() {
        return useS3
                && accessKey != null && !accessKey.isBlank()
                && secretKey != null && !secretKey.isBlank()
                && bucket != null && !bucket.isBlank()
                && region != null && !region.isBlank();
    }

    /** Mirrors Node s3Key(filename): `${S3_PREFIX}/${filename}` with duplicate slashes collapsed. */
    private String s3Key(String filename) {
        return (s3Prefix + "/" + filename).replaceAll("/+", "/");
    }

    /** Lazily built S3 client (only when S3 is enabled with explicit creds); app boots without AWS. */
    S3Client s3() {
        S3Client local = s3;
        if (local == null) {
            synchronized (this) {
                local = s3;
                if (local == null) {
                    local = S3Client.builder()
                            .region(Region.of(region))
                            .credentialsProvider(StaticCredentialsProvider.create(
                                    AwsBasicCredentials.create(accessKey, secretKey)))
                            .build();
                    s3 = local;
                }
            }
        }
        return local;
    }
    @jakarta.annotation.PreDestroy void closeClient(){S3Client owned=s3;if(owned!=null)owned.close();}

    /** Mirrors applyCdnUrlsToManifest: only rewrites when a CDN base is configured. */
    private void applyCdnUrls(Document manifest) {
        if (cdnBaseUrl == null || cdnBaseUrl.isEmpty()) {
            return;
        }
        String base = cdnBaseUrl.replaceAll("/$", "");
        manifest.put("androidBundleUrl", base + "/index.android.bundle");
        manifest.put("iosBundleUrl", base + "/index.ios.bundle");
    }

    static final int MAX_BYTES=50*1024*1024;
    private static final Set<String> FILES=Set.of("manifest.json","index.android.bundle","index.ios.bundle","themes/manifest.json","themes/theme.json");
    record FileStat(long size,Date lastModified){}
    Path root(){return Paths.get(bundlesDir).toAbsolutePath().normalize();}
    Path local(String name){if(!FILES.contains(name))throw new IllegalArgumentException("OTA_PATH_REJECTED");Path file=root().resolve(name).normalize();if(!file.startsWith(root()))throw new IllegalArgumentException("OTA_PATH_REJECTED");return file;}
    boolean localExists(String name){return Files.exists(local(name),LinkOption.NOFOLLOW_LINKS);}
    byte[] readBuffer(String name){
        local(name); // whitelist applies even to a configured S3 prefix
        if(s3Enabled())try(var in=s3().getObject(GetObjectRequest.builder().bucket(bucket).key(s3Key(name)).build())){return limited(in);}catch(Exception ignored){/* source S3 -> local fallback */}
        return localBuffer(name);
    }
    byte[] localBuffer(String name){Path file=local(name);if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return null;safePath(file);try(var in=Files.newInputStream(file)){return limited(in);}catch(IOException failure){throw new UncheckedIOException(failure);}}
    String readText(String name){byte[] bytes=readBuffer(name);return bytes==null?null:new String(bytes,StandardCharsets.UTF_8);}
    Object localJson(String name){byte[] bytes=localBuffer(name);return bytes==null?null:parse(new String(bytes,StandardCharsets.UTF_8));}
    FileStat localStat(String name){Path file=local(name);if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return null;safePath(file);try{return new FileStat(Files.size(file),new Date(Files.getLastModifiedTime(file).toMillis()));}catch(IOException failure){throw new UncheckedIOException(failure);}}
    FileStat stat(String name){FileStat local=localStat(name);if(local!=null)return local;if(s3Enabled())try{var result=s3().headObject(software.amazon.awssdk.services.s3.model.HeadObjectRequest.builder().bucket(bucket).key(s3Key(name)).build());return new FileStat(result.contentLength()==null?0:result.contentLength(),result.lastModified()==null?new Date():Date.from(result.lastModified()));}catch(Exception ignored){}return null;}
    String resolve(String base,String name){return cdnBaseUrl!=null&&!cdnBaseUrl.isEmpty()?cdnBaseUrl.replaceFirst("/$","")+"/"+name:base+"/api/updates/"+name;}
    void writeLocal(String name,byte[] bytes){Path file=local(name);writableRoot();safePath(file);try{Files.createDirectories(file.getParent());Files.write(file,bytes);}catch(IOException failure){throw new UncheckedIOException(failure);}}
    void uploadManifest(byte[] bytes){if(s3Enabled())s3().putObject(software.amazon.awssdk.services.s3.model.PutObjectRequest.builder().bucket(bucket).key(s3Key("manifest.json")).contentType("application/json").build(),software.amazon.awssdk.core.sync.RequestBody.fromBytes(bytes));}
    List<String> clear(){
        validateWriteRoot();List<String> removed=new ArrayList<>();if(!Files.exists(root(),LinkOption.NOFOLLOW_LINKS))return removed;safePath(root());
        try(var children=Files.list(root())){for(Path child:children.sorted().toList()){safePath(child);if(Files.isDirectory(child,LinkOption.NOFOLLOW_LINKS))throw new IOException("OTA_CLEAR_DIRECTORY_REJECTED");Files.delete(child);removed.add(child.getFileName().toString());}return removed;}catch(IOException failure){throw new UncheckedIOException(failure);}
    }
    void validateWriteRoot(){Path r=root();if(r.getParent()==null||!"update-bundles".equals(String.valueOf(r.getFileName())))throw new IllegalStateException("OTA_DEDICATED_DIRECTORY_REQUIRED");safePath(r);}
    private void writableRoot(){validateWriteRoot();try{Files.createDirectories(root().resolve("themes"));}catch(IOException failure){throw new UncheckedIOException(failure);}}
    private static void safePath(Path file){for(Path at=file;at!=null;at=at.getParent())if(Files.isSymbolicLink(at))throw new IllegalStateException("OTA_SYMLINK_REJECTED");}
    private static byte[] limited(InputStream in)throws IOException{byte[] bytes=in.readNBytes(MAX_BYTES+1);if(bytes.length>MAX_BYTES)throw new IOException("OTA_RESOURCE_TOO_LARGE");return bytes;}
    static Object parse(String value){try{return new ObjectMapper().readValue(value,Object.class);}catch(IOException failure){throw new UncheckedIOException(failure);}}
    static byte[] json(Object value){try{return new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsBytes(value);}catch(IOException failure){throw new UncheckedIOException(failure);}}
    static boolean truthy(Object value){return value!=null&&!Boolean.FALSE.equals(value)&&!(value instanceof String s&&s.isEmpty())&&!(value instanceof Number n&&(n.doubleValue()==0||Double.isNaN(n.doubleValue())));}
    static Object or(Object value,Object fallback){return truthy(value)?value:fallback;}
    static String digest(String algorithm,byte[] bytes){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance(algorithm).digest(bytes));}catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}}
    static String size(long bytes){if(bytes==0)return "0 Bytes";int n=(int)Math.floor(Math.log(bytes)/Math.log(1024));double value=bytes/Math.pow(1024,n);String formatted=java.math.BigDecimal.valueOf(value).setScale(2,java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();return formatted+" "+List.of("Bytes","KB","MB","GB").get(n);}
}
