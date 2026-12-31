package com.rescale.jobs;

import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class StatusTypeTest {
    @Test
    void onlyAllowsForwardTransitions() {
        var allowed = Set.of("PENDING-RUNNING", "PENDING-FAILED", "RUNNING-COMPLETED", "RUNNING-FAILED");
        for (var from : StatusType.values()) {
            for (var to : StatusType.values()) {
                String pair = from + "-" + to;
                assertEquals(allowed.contains(pair), from.canTransitionTo(to), pair);
            }
        }
    }
}
