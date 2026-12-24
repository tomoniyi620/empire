package com.empire.investments.portal;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Private storage for portal documents (IDs, BVN slips, bank statements, photos).
 * These files are never given a public link: they are only served through the API to the owner
 * and to the staff department allowed to see them.
 *
 * Uses a separate, private Cloudflare R2 bucket when empire.private.r2-bucket is set.
 * Your existing bucket is served publicly through uploads.tailoredprecisely.com, so do not reuse it.
 * Without a private bucket, files are kept on the server disk in empire.private.dir.
 */
@Component
public class PrivateStorage {

    private static final Logger log = LoggerFactory.getLogger(PrivateStorage.class);

    @Value("${empire.private.r2-bucket:}")
    private String bucket;
    @Value("${cloudflare.r2.endpoint:}")
    private String endpoint;
    @Value("${cloudflare.r2.access-key:}")
    private String accessKey;
    @Value("${cloudflare.r2.secret:}")
    private String secretKey;
    @Value("${empire.private.dir:./private-uploads}")
    private String dir;

    private S3Client s3;

    @PostConstruct
    void init() {
        if (bucket != null && !bucket.isBlank() && endpoint != null && !endpoint.isBlank()) {
            s3 = S3Client.builder()
                    .endpointOverride(URI.create(endpoint))
                    .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey, secretKey)))
                    .region(Region.of("auto"))
                    .forcePathStyle(true)
                    .build();
            log.info("Portal documents: private R2 bucket {}", bucket);
        } else {
            log.info("Portal documents: server folder {}", Paths.get(dir).toAbsolutePath());
        }
    }

    public void put(String key, byte[] bytes, String contentType) throws IOException {
        if (s3 != null) {
            s3.putObject(PutObjectRequest.builder().bucket(bucket).key(key).contentType(contentType).build(),
                    RequestBody.fromBytes(bytes));
        } else {
            Path p = resolve(key);
            Files.createDirectories(p.getParent());
            Files.write(p, bytes);
        }
    }

    public byte[] get(String key) throws IOException {
        if (s3 != null) {
            return s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build()).asByteArray();
        }
        return Files.readAllBytes(resolve(key));
    }

    /** Removes a stored file; a file that is already gone is not an error. */
    public void delete(String key) throws IOException {
        if (s3 != null) {
            s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
        } else {
            Files.deleteIfExists(resolve(key));
        }
    }

    private Path resolve(String key) {
        Path base = Paths.get(dir).toAbsolutePath().normalize();
        Path p = base.resolve(key).normalize();
        if (!p.startsWith(base)) throw new IllegalArgumentException("Bad key");
        return p;
    }
}
