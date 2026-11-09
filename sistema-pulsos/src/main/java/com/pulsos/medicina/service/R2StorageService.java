package com.pulsos.medicina.service;

import java.io.IOException;
import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

@Service
public class R2StorageService {

    private final S3Client s3;
    private final String bucket;

    public R2StorageService(
            S3Client s3,
            @Value("${R2_BUCKET:pulsos-medicina-adjuntos}") String bucket) {
        this.s3 = s3;
        this.bucket = bucket;
    }

    private String key(String filename) {
        return "uploads/" + Path.of(filename).getFileName();
    }

    public void subir(String filename, MultipartFile file)
            throws IOException {

        try (var input = file.getInputStream()) {
            s3.putObject(
                PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(key(filename))
                    .contentType(file.getContentType() != null
                        ? file.getContentType()
                        : "application/octet-stream")
                    .build(),
                RequestBody.fromInputStream(input, file.getSize())
            );
        }
    }

    public Resource descargar(String filename) {
        try {
            ResponseInputStream<GetObjectResponse> stream =
                s3.getObject(GetObjectRequest.builder()
                    .bucket(bucket)
                    .key(key(filename))
                    .build());

            return new InputStreamResource(stream);

        } catch (NoSuchKeyException e) {
            return null;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return null;
            }
            throw new RuntimeException(
                "Error descargando adjunto de R2", e);
        }
    }

    public void eliminar(String filename) {
        s3.deleteObject(DeleteObjectRequest.builder()
            .bucket(bucket)
            .key(key(filename))
            .build());
    }
}
