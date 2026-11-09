package com.pulsos.medicina.config;

import java.net.URI;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Configuration
public class R2Config {

    @Bean(destroyMethod = "close")
    public S3Client s3Client(
            @Value("${R2_ACCOUNT_ID}") String accountId,
            @Value("${R2_ACCESS_KEY_ID}") String accessKey,
            @Value("${R2_SECRET_ACCESS_KEY}") String secretKey) {

        return S3Client.builder()
                .endpointOverride(URI.create(
                    "https://" + accountId + ".r2.cloudflarestorage.com"))
                .region(Region.of("auto"))
                .credentialsProvider(
                    StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(accessKey, secretKey)))
                .build();
    }
}
