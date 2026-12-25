package com.stablecoin.payments.risk;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GrpcChannelFactory;
import stablecoin.v1.RiskServiceGrpc;

/** The "risk" channel's target comes from spring.grpc.client.channel.risk in application.yml. */
@Configuration(proxyBeanMethods = false)
class RiskClientConfig {

    @Bean
    RiskClient riskClient(
            GrpcChannelFactory channels, @Value("${payments.risk.deadline:2s}") Duration deadline) {
        return new RiskClient(RiskServiceGrpc.newBlockingStub(channels.createChannel("risk")), deadline);
    }
}
