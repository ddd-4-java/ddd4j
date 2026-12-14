/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 */
package io.ddd4j.mq.lifecycle;

import io.ddd4j.core.health.ReadinessContributor;
import io.ddd4j.core.health.ReadinessResult;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 将MQ启动状态映射为框架无关Readiness。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class MQReadinessContributor implements ReadinessContributor {

    /**
     * 保存消息组件当前启动结果的状态对象。
     */
    private final MQStartupStatus status;

    /**
     * 创建基于 MQ 启动状态的就绪检查贡献者。
     *
     * @param status MQ 启动状态
     */
    public MQReadinessContributor(MQStartupStatus status) {
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    /**
     * 执行当前实现对应的检查。
     *
     * <p>此实现调用 <code>status.snapshot()</code>。</p>
     *
     * @return 实际返回<code>ReadinessResult.ready(name)</code>
     */
    @Override
    public ReadinessResult check() {
        MQStartupStatus.Snapshot snapshot = status.snapshot();
        String name = "mq-" + snapshot.broker();
        if (snapshot.state() == MQStartupState.READY) {
            return ReadinessResult.ready(name);
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("state", snapshot.state().name());
        details.put("failures", String.valueOf(snapshot.failures().size()));
        if (!snapshot.failures().isEmpty()) {
            details.put("reason", snapshot.failures().get(0).reason());
        }
        return new ReadinessResult(name, false, details);
    }
}
