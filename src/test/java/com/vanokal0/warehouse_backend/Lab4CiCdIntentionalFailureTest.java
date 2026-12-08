package com.vanokal0.warehouse_backend;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

// TEMPORARY: intentional failure for the Laboratory Work 4 CI/CD negative scenario; removed in the next commit.
class Lab4CiCdIntentionalFailureTest {

    @Test
    void intentionalFailureBlocksRailwayDeployment() {
        int actualSum = Math.addExact(2, 2);
        assertEquals(5, actualSum,
                "INTENTIONAL Lab 4 CI/CD demonstration failure: this test must fail Backend CI so that "
                        + "Railway 'Wait for CI' blocks deployment of this commit");
    }
}
