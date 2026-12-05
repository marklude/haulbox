package com.haulbox.common.security;

import io.grpc.netty.shaded.io.grpc.netty.GrpcSslContexts;
import io.grpc.netty.shaded.io.netty.handler.ssl.ClientAuth;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;

import javax.net.ssl.SSLException;
import java.io.File;
import java.nio.file.Path;

/**
 * Factory for building mutual-TLS (mTLS) Netty SslContext instances for gRPC servers and clients.
 */
public final class MtlsSslContextFactory {

    private MtlsSslContextFactory() {
    }

    public static SslContext forGrpcServer(Path certChainPath, Path privateKeyPath, Path trustCertCollectionPath)
            throws SSLException {
        File certChain = certChainPath.toFile();
        File privateKey = privateKeyPath.toFile();
        File trustCert = trustCertCollectionPath.toFile();
        validateFiles(certChain, privateKey, trustCert);

        return GrpcSslContexts.forServer(certChain, privateKey)
                .trustManager(trustCert)
                .clientAuth(ClientAuth.REQUIRE)
                .build();
    }

    public static SslContext forGrpcClient(Path certChainPath, Path privateKeyPath, Path trustCertCollectionPath)
            throws SSLException {
        File certChain = certChainPath.toFile();
        File privateKey = privateKeyPath.toFile();
        File trustCert = trustCertCollectionPath.toFile();
        validateFiles(certChain, privateKey, trustCert);

        return GrpcSslContexts.forClient()
                .trustManager(trustCert)
                .keyManager(certChain, privateKey)
                .build();
    }

    private static void validateFiles(File... files) {
        for (File file : files) {
            if (!file.exists() || !file.isFile()) {
                throw new IllegalStateException("Required mTLS certificate file not found: " + file.getAbsolutePath());
            }
        }
    }
}
