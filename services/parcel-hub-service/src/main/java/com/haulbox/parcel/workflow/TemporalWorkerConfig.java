package com.haulbox.parcel.workflow;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.serviceclient.WorkflowServiceStubs;
import io.temporal.serviceclient.WorkflowServiceStubsOptions;
import io.temporal.worker.Worker;
import io.temporal.worker.WorkerFactory;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(name = "haulbox.temporal.enabled", havingValue = "true", matchIfMissing = true)
public class TemporalWorkerConfig {

    private static final Logger log = LoggerFactory.getLogger(TemporalWorkerConfig.class);

    private WorkerFactory workerFactory;
    private WorkflowServiceStubs serviceStubs;

    @Bean
    public WorkflowServiceStubs workflowServiceStubs(
            @Value("${haulbox.temporal.target:localhost:7233}") String target
    ) {
        log.info("Connecting Temporal WorkflowServiceStubs to {}", target);
        this.serviceStubs = WorkflowServiceStubs.newServiceStubs(
                WorkflowServiceStubsOptions.newBuilder()
                        .setTarget(target)
                        .build()
        );
        return this.serviceStubs;
    }

    @Bean
    public WorkflowClient workflowClient(
            WorkflowServiceStubs stubs,
            @Value("${haulbox.temporal.namespace:default}") String namespace
    ) {
        return WorkflowClient.newInstance(
                stubs,
                WorkflowClientOptions.newBuilder()
                        .setNamespace(namespace)
                        .build()
        );
    }

    @Bean
    public WorkerFactory workerFactory(
            WorkflowClient workflowClient,
            CrossDockActivitiesImpl activities,
            @Value("${haulbox.temporal.task-queue:HAULBOX_CROSSDOCK_QUEUE}") String taskQueue
    ) {
        this.workerFactory = WorkerFactory.newInstance(workflowClient);
        Worker worker = workerFactory.newWorker(taskQueue);
        worker.registerWorkflowImplementationTypes(CrossDockWorkflowImpl.class);
        worker.registerActivitiesImplementations(activities);
        workerFactory.start();
        log.info("Temporal Worker started on task queue {}", taskQueue);
        return this.workerFactory;
    }

    @PreDestroy
    public void shutdown() {
        if (workerFactory != null) {
            workerFactory.shutdown();
        }
        if (serviceStubs != null) {
            serviceStubs.shutdown();
        }
    }
}
