package com.haulbox.parcel.workflow;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class CrossDockWorkflowTest {

    private static final String TASK_QUEUE = "TEST_CROSSDOCK_QUEUE";

    private TestWorkflowEnvironment testEnv;
    private CrossDockActivities activities;

    @BeforeEach
    void setUp() {
        testEnv = TestWorkflowEnvironment.newInstance();
        Worker worker = testEnv.newWorker(TASK_QUEUE);
        worker.registerWorkflowImplementationTypes(CrossDockWorkflowImpl.class);
        activities = mock(CrossDockActivities.class, withSettings().withoutAnnotations());
        worker.registerActivitiesImplementations(activities);
        testEnv.start();
    }

    @AfterEach
    void tearDown() {
        testEnv.close();
    }

    @Test
    void happyPathReservesTrailerAndCompletesOnPhysicalLoadSignal() {
        when(activities.reserveOutboundTrailer(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(new CrossDockActivities.ReservationOutcome(
                        true, "trl-out-201", "HBX-TRL-7101", "OUT-01", "2026-12-05T20:00:00Z", "Reserved"
                ));

        WorkflowClient client = testEnv.getWorkflowClient();
        CrossDockWorkflow workflow = client.newWorkflowStub(
                CrossDockWorkflow.class,
                WorkflowOptions.newBuilder().setTaskQueue(TASK_QUEUE).build()
        );

        WorkflowClient.start(workflow::execute, new CrossDockWorkflow.CrossDockRequest(
                "pcl-1", "HBX-TEST-1", "HUB-MSP-02", "HUB-EWR-01", "IN-01", 10.0
        ));

        workflow.confirmPhysicalLoad("OP-42");

        CrossDockWorkflow.CrossDockResult result =
                WorkflowStub.fromTyped(workflow).getResult(CrossDockWorkflow.CrossDockResult.class);

        assertThat(result.finalStatus()).isEqualTo("LOADED_ON_TRAILER");
        assertThat(result.outboundTrailerCode()).isEqualTo("HBX-TRL-7101");
        verify(activities).markLoadedOnTrailer("pcl-1", "HBX-TEST-1", "trl-out-201", "HBX-TRL-7101", "OUT-01", "OP-42");
    }

    @Test
    void cancellationTriggersSagaCompensationReleasingTrailerCapacity() {
        when(activities.reserveOutboundTrailer(anyString(), anyString(), anyString(), anyDouble()))
                .thenReturn(new CrossDockActivities.ReservationOutcome(
                        true, "trl-out-202", "HBX-TRL-7208", "OUT-02", "2026-12-05T20:00:00Z", "Reserved"
                ));

        WorkflowClient client = testEnv.getWorkflowClient();
        CrossDockWorkflow workflow = client.newWorkflowStub(
                CrossDockWorkflow.class,
                WorkflowOptions.newBuilder().setTaskQueue(TASK_QUEUE).build()
        );

        WorkflowClient.start(workflow::execute, new CrossDockWorkflow.CrossDockRequest(
                "pcl-2", "HBX-TEST-2", "HUB-MSP-02", "HUB-DFW-01", "IN-02", 15.0
        ));

        workflow.cancelCrossDock("Damaged carton");

        CrossDockWorkflow.CrossDockResult result =
                WorkflowStub.fromTyped(workflow).getResult(CrossDockWorkflow.CrossDockResult.class);

        assertThat(result.finalStatus()).isEqualTo("CANCELLED");
        verify(activities).releaseOutboundTrailer("pcl-2", "trl-out-202", 15.0);
        verify(activities).markTerminalException("pcl-2", "HBX-TEST-2", "CANCELLED", "Damaged carton");
    }
}
