package com.haulbox.parcel.grpc;

import com.haulbox.common.security.MtlsSslContextFactory;
import com.haulbox.proto.fleet.v1.FleetServiceGrpc;
import com.haulbox.proto.fleet.v1.ReleaseCapacityRequest;
import com.haulbox.proto.fleet.v1.ReleaseCapacityResponse;
import com.haulbox.proto.fleet.v1.ReserveCapacityRequest;
import com.haulbox.proto.fleet.v1.ReserveCapacityResponse;
import io.grpc.ManagedChannel;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.netty.handler.ssl.SslContext;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * gRPC client calling fleet-service over Netty with optional mutual TLS (mTLS).
 */
@Component
public class FleetGrpcClient {

    private static final Logger log = LoggerFactory.getLogger(FleetGrpcClient.class);

    private final String host;
    private final int port;
    private final String authority;
    private final boolean mtlsEnabled;
    private final String certChainPath;
    private final String privateKeyPath;
    private final String trustCertPath;

    private ManagedChannel channel;
    private FleetServiceGrpc.FleetServiceBlockingStub blockingStub;

    public FleetGrpcClient(
            @Value("${haulbox.fleet-grpc.host:localhost}") String host,
            @Value("${haulbox.fleet-grpc.port:9091}") int port,
            @Value("${haulbox.fleet-grpc.authority:fleet-service}") String authority,
            @Value("${haulbox.fleet-grpc.mtls.enabled:false}") boolean mtlsEnabled,
            @Value("${haulbox.fleet-grpc.mtls.cert-chain-path:/certs/parcel-hub-service.crt}") String certChainPath,
            @Value("${haulbox.fleet-grpc.mtls.private-key-path:/certs/parcel-hub-service.key}") String privateKeyPath,
            @Value("${haulbox.fleet-grpc.mtls.trust-cert-path:/certs/ca.crt}") String trustCertPath
    ) {
        this.host = host;
        this.port = port;
        this.authority = authority;
        this.mtlsEnabled = mtlsEnabled;
        this.certChainPath = certChainPath;
        this.privateKeyPath = privateKeyPath;
        this.trustCertPath = trustCertPath;
    }

    @PostConstruct
    public void init() throws SSLException {
        NettyChannelBuilder builder = NettyChannelBuilder.forAddress(host, port)
                .keepAliveTime(30, TimeUnit.SECONDS)
                .keepAliveTimeout(10, TimeUnit.SECONDS);

        if (mtlsEnabled) {
            SslContext sslContext = MtlsSslContextFactory.forGrpcClient(
                    Path.of(certChainPath),
                    Path.of(privateKeyPath),
                    Path.of(trustCertPath)
            );
            builder.sslContext(sslContext).overrideAuthority(authority);
            log.info("Fleet gRPC client configured for {}:{} with mTLS", host, port);
        } else {
            builder.usePlaintext();
            log.info("Fleet gRPC client configured for {}:{} (plaintext dev mode)", host, port);
        }

        this.channel = builder.build();
        this.blockingStub = FleetServiceGrpc.newBlockingStub(channel);
    }

    public ReserveCapacityResponse reserveOutboundCapacity(
            String parcelId,
            String trackingNumber,
            String destinationHub,
            double weightKg
    ) {
        return blockingStub
                .withDeadlineAfter(5, TimeUnit.SECONDS)
                .reserveOutboundCapacity(ReserveCapacityRequest.newBuilder()
                        .setParcelId(parcelId)
                        .setTrackingNumber(trackingNumber)
                        .setDestinationHub(destinationHub)
                        .setWeightKg(weightKg)
                        .build());
    }

    public ReleaseCapacityResponse releaseOutboundCapacity(
            String parcelId,
            String trailerId,
            double weightKg
    ) {
        return blockingStub
                .withDeadlineAfter(5, TimeUnit.SECONDS)
                .releaseOutboundCapacity(ReleaseCapacityRequest.newBuilder()
                        .setParcelId(parcelId)
                        .setTrailerId(trailerId)
                        .setWeightKg(weightKg)
                        .build());
    }

    @PreDestroy
    public void shutdown() {
        if (channel != null) {
            channel.shutdown();
            try {
                if (!channel.awaitTermination(5, TimeUnit.SECONDS)) {
                    channel.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                channel.shutdownNow();
            }
        }
    }
}
