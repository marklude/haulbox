package com.haulbox.fleet.grpc;

import com.haulbox.common.concurrency.VirtualThreadExecutors;
import com.haulbox.common.security.MtlsSslContextFactory;
import io.grpc.Server;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Manages the Netty gRPC server with Java 21 Virtual Threads and optional mTLS enforcement.
 */
@Component
public class FleetGrpcServerLifecycle {

    private static final Logger log = LoggerFactory.getLogger(FleetGrpcServerLifecycle.class);

    private final FleetGrpcService fleetGrpcService;
    private final int port;
    private final boolean mtlsEnabled;
    private final String certChainPath;
    private final String privateKeyPath;
    private final String trustCertPath;

    private Server server;
    private ExecutorService grpcExecutor;

    public FleetGrpcServerLifecycle(
            FleetGrpcService fleetGrpcService,
            @Value("${haulbox.grpc.port:9091}") int port,
            @Value("${haulbox.grpc.mtls.enabled:false}") boolean mtlsEnabled,
            @Value("${haulbox.grpc.mtls.cert-chain-path:/certs/fleet-service.crt}") String certChainPath,
            @Value("${haulbox.grpc.mtls.private-key-path:/certs/fleet-service.key}") String privateKeyPath,
            @Value("${haulbox.grpc.mtls.trust-cert-path:/certs/ca.crt}") String trustCertPath
    ) {
        this.fleetGrpcService = fleetGrpcService;
        this.port = port;
        this.mtlsEnabled = mtlsEnabled;
        this.certChainPath = certChainPath;
        this.privateKeyPath = privateKeyPath;
        this.trustCertPath = trustCertPath;
    }

    @PostConstruct
    public void start() throws IOException {
        if (port <= 0) {
            log.info("Fleet gRPC server disabled (port={})", port);
            return;
        }
        this.grpcExecutor = VirtualThreadExecutors.newNamedVirtualExecutor("fleet-grpc-vt");
        NettyServerBuilder builder = NettyServerBuilder.forPort(port)
                .executor(grpcExecutor)
                .addService(fleetGrpcService);

        if (mtlsEnabled) {
            SslContext sslContext = MtlsSslContextFactory.forGrpcServer(
                    Path.of(certChainPath),
                    Path.of(privateKeyPath),
                    Path.of(trustCertPath)
            );
            builder.sslContext(sslContext);
            log.info("Fleet gRPC server starting on port {} with mTLS REQUIRED", port);
        } else {
            log.info("Fleet gRPC server starting on port {} (plaintext dev mode)", port);
        }

        this.server = builder.build().start();
    }

    @PreDestroy
    public void stop() {
        if (server != null) {
            server.shutdown();
            try {
                if (!server.awaitTermination(5, TimeUnit.SECONDS)) {
                    server.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                server.shutdownNow();
            }
        }
        if (grpcExecutor != null) {
            grpcExecutor.shutdown();
        }
    }
}
