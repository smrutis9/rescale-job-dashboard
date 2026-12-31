package com.rescale.jobs;

public enum StatusType {
    PENDING, RUNNING, COMPLETED, FAILED;

    boolean canTransitionTo(StatusType next) {
        return switch (this) {
            case PENDING -> next == RUNNING || next == FAILED;
            case RUNNING -> next == COMPLETED || next == FAILED;
            case COMPLETED, FAILED -> false;
        };
    }
}
