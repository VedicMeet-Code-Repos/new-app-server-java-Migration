package com.vedicmeet.appserver.updates;

import com.vedicmeet.appserver.cache.CacheService;
import jakarta.annotation.PostConstruct;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import java.io.*;
import java.lang.management.ManagementFactory;
import static com.vedicmeet.appserver.updates.UpdatesService.*;

/** Complete source OTA operations. Local files/S3 are not Mongo or financial state. */
@Service
public class UpdatesOperationsService {
    private final UpdatesService storage;private final CacheService cache;
    private final boolean enabled,reviewed,writes,clearEnabled;private final String owner,environment;
    public UpdatesOperationsService(UpdatesService storage,CacheService cache,
            @Value("${vedicmeet.bundles.execution-enabled:false}")boolean enabled,
            @Value("${vedicmeet.bundles.review-approved:false}")boolean reviewed,
            @Value("${vedicmeet.migration.writes-enabled:false}")boolean writes,
            @Value("${vedicmeet.ownership.ota:}")String owner,
            @Value("${vedicmeet.bundles.clear-enabled:false}")boolean clearEnabled,
            @Value("${NODE_ENV:local}")String environment){this.storage=storage;this.cache=cache;this.enabled=enabled;this.reviewed=reviewed;this.writes=writes;this.owner=owner;this.clearEnabled=clearEnabled;this.environment=environment;}
    @PostConstruct public void activation(){if(enabled){requireWrite();storage.validateWriteRoot();}if(clearEnabled&&!enabled)throw new IllegalStateException("OTA_CLEAR_REQUIRES_EXECUTION");}
    void requireWrite(){if(!enabled||!reviewed||!writes||!"java".equals(owner))throw new Disabled();}
    static class Disabled extends RuntimeException{Disabled(){super("OTA execution is disabled");}}
    static class Rejected extends RuntimeException{final int status;Rejected(int status,String message){super(message);this.status=status;}}
    static class SourceFailure extends RuntimeException{final String operation;SourceFailure(String operation,RuntimeException cause){super("OTA_OPERATION_FAILED",cause);this.operation=operation;}}

    byte[] bundle(String platform){byte[] value=storage.readBuffer("index."+platform+".bundle");if(value==null)throw new Rejected(404,(platform.equals("ios")?"iOS":"Android")+" bundle not found");return value;}
    Object checksum(String platform){
        if(!Set.of("android","ios").contains(platform))throw new Rejected(400,"Invalid platform. Use \"android\" or \"ios\".");
        byte[] value=storage.readBuffer("index."+platform+".bundle");if(value==null)throw new Rejected(404,platform+" bundle not found");var stat=storage.stat("index."+platform+".bundle");
        return new Document("success",true).append("platform",platform).append("checksums",new Document("md5",digest("MD5",value)).append("sha256",digest("SHA-256",value)))
                .append("fileInfo",new Document("size",value.length).append("sizeFormatted",size(value.length)).append("lastModified",stat==null?null:stat.lastModified()));
    }
    Object themeManifest(String base){if(!storage.localExists("themes/manifest.json"))throw new Rejected(404,"Theme manifest not found");Object value=storage.localJson("themes/manifest.json");if(value instanceof Map<?,?> map){Document copy=new Document();map.forEach((k,v)->copy.put(String.valueOf(k),v));copy.put("themeUrl",base+"/api/updates/theme/theme.json");return copy;}if(value==null)throw new IllegalStateException("OTA_MANIFEST_NULL");return value;}
    Object theme(String version){String key="theme:config:"+(version==null||version.isEmpty()?"latest":version);Object cached=cache.get(key,Object.class);if(truthy(cached))return cached;if(!storage.localExists("themes/theme.json"))throw new Rejected(404,"Theme configuration not found");Object value=storage.localJson("themes/theme.json");cache.set(key,value,21600);return value;}
    Object themeStatus(){boolean manifest=storage.localExists("themes/manifest.json"),config=storage.localExists("themes/theme.json");Object m=manifest?storage.localJson("themes/manifest.json"):null,c=config?storage.localJson("themes/theme.json"):null;return new Document("success",true).append("manifest",new Document("exists",manifest).append("data",m)).append("themeConfig",new Document("exists",config).append("hasData",truthy(c)));}
    Object status(String base){
        boolean exists=storage.localExists("manifest.json");Document server=runtime(base);
        return new Document("success",true).append("data",new Document("server",server)
                .append("manifest",new Document("exists",exists).append("data",exists?storage.localJson("manifest.json"):null))
                .append("bundles",new Document("android",bundleStatus(base,"android")).append("ios",bundleStatus(base,"ios")))
                .append("directories",new Document("bundlesDir",storage.root().toString()).append("manifestFile",storage.local("manifest.json").toString()))
                .append("endpoints",new Document("manifest",base+"/api/updates/manifest.json").append("androidBundle",base+"/api/updates/index.android.bundle").append("iosBundle",base+"/api/updates/index.ios.bundle").append("status",base+"/api/updates/status")));
    }
    Object health(){return new Document("status","healthy").append("timestamp",new Date()).append("server",new Document("environment",environment).append("nodeVersion",runtimeVersion()).append("uptime",ManagementFactory.getRuntimeMXBean().getUptime()/1000.0))
            .append("bundles",new Document("android",storage.localExists("index.android.bundle")).append("ios",storage.localExists("index.ios.bundle")).append("manifest",storage.localExists("manifest.json")))
            .append("directories",new Document("bundlesDir",java.nio.file.Files.exists(storage.root())).append("writable",true));}
    private Document bundleStatus(String base,String platform){var stat=storage.localStat("index."+platform+".bundle");return new Document("exists",stat!=null).append("size",stat==null?0:stat.size()).append("sizeFormatted",size(stat==null?0:stat.size())).append("lastModified",stat==null?null:stat.lastModified()).append("url",base+"/api/updates/index."+platform+".bundle");}
    private Document runtime(String base){String os=System.getProperty("os.name","").toLowerCase(Locale.ROOT),arch=System.getProperty("os.arch","");return new Document("baseUrl",base).append("environment",environment).append("nodeVersion",runtimeVersion()).append("platform",os.contains("win")?"win32":os.contains("mac")?"darwin":os.contains("linux")?"linux":os).append("arch",arch.equals("aarch64")?"arm64":arch.equals("amd64")?"x64":arch);}
    private static String runtimeVersion(){return "Java/"+System.getProperty("java.version");}
    private static String now(){return java.time.format.DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneOffset.UTC).format(java.time.Instant.now());}

    Object generate(Map<String,Object> body,String base){requireWrite();if(!truthy(body.get("version")))throw new Rejected(400,"Version is required");Document info=runtime(base);info.remove("baseUrl");
        Document manifest=new Document("version",body.get("version")).append("minVersionSupported",or(body.get("minVersionSupported"),"1.0.0"))
                .append("androidBundleUrl",storage.resolve(base,"index.android.bundle")).append("iosBundleUrl",storage.resolve(base,"index.ios.bundle"))
                .append("timestamp",now()).append("description",or(body.get("description"),"Production bundle for VedicMeet User App")).append("checksum",null).append("buildInfo",info);
        byte[] android=storage.readBuffer("index.android.bundle");if(android!=null)manifest.put("checksum",digest("MD5",android));
        byte[] bytes=json(manifest);storage.writeLocal("manifest.json",bytes);storage.uploadManifest(bytes);cache.invalidate("app:manifest:*");
        return new Document("success",true).append("message","Manifest generated successfully").append("manifest",manifest);
    }
    Object upload(MultipartFile file,String platform){requireWrite();if(file==null)throw new Rejected(400,"No bundle file provided. Use field name \"bundle\".");if(file.isEmpty())throw new Rejected(400,"File is empty");if(file.getSize()>MAX_BYTES)throw new Rejected(400,"File size exceeds 50MB limit");
        byte[] bytes;try(var in=file.getInputStream()){bytes=in.readNBytes(MAX_BYTES+1);}catch(IOException failure){throw new UncheckedIOException(failure);}if(bytes.length==0)throw new Rejected(400,"File is empty");if(bytes.length>MAX_BYTES)throw new Rejected(400,"File size exceeds 50MB limit");
        String name="index."+platform+".bundle";try{storage.writeLocal(name,bytes);}catch(RuntimeException failure){throw new SourceFailure("Error saving bundle file",failure);}return new Document("success",true).append("message",(platform.equals("ios")?"iOS":"Android")+" bundle uploaded successfully").append("fileInfo",new Document("name",file.getOriginalFilename()).append("size",size(bytes.length)).append("path",storage.local(name).toString()));
    }
    Object uploadTheme(Map<String,Object> body,String base){requireWrite();Object config=body.get("themeConfig"),version=body.get("version");if(!truthy(config))throw new Rejected(400,"Theme configuration is required");if(!truthy(version))throw new Rejected(400,"Version is required");storage.writeLocal("themes/theme.json",json(config));Object minimum=config instanceof Map<?,?> map?map.get("minVersionSupported"):null;
        Document manifest=new Document("version",version).append("themeUrl",base+"/api/updates/theme/theme.json").append("timestamp",now()).append("description",or(body.get("description"),"Theme configuration")).append("minVersionSupported",or(minimum,"1.0.0"));
        storage.writeLocal("themes/manifest.json",json(manifest));cache.invalidate("theme:config:*");return new Document("success",true).append("message","Theme configuration uploaded successfully").append("manifest",manifest);
    }
    Object clear(){requireWrite();if(!clearEnabled)throw new Disabled();List<String> files=storage.clear();return new Document("success",true).append("message","All bundles and manifest cleared").append("clearedFiles",files).append("count",files.size());}
}
