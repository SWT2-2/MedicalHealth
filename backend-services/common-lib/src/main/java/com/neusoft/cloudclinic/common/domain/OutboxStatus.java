package com.neusoft.cloudclinic.common.domain;

public enum OutboxStatus {
    NEW,
    PUBLISHING,
    PUBLISHED,
    PARTIAL_FAILED,
    FAILED,
    SKIPPED,
    DEAD_LETTERED
}
