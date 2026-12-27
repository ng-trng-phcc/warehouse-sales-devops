package edu.devops.warehouse.common;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.fail;

class IntentionalFailureTest {
    @Test
    void demonstratesCiRejectsFailingTests() {
        fail("Intentional failure for CI rejection demonstration; do not merge.");
    }
}
