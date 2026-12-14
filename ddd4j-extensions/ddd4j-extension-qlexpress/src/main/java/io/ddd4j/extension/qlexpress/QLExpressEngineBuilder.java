/*
 * Copyright (c) 2024-2026 ddd4j project. All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.ddd4j.extension.qlexpress;

import com.alibaba.qlexpress4.InitOptions;
import com.alibaba.qlexpress4.security.QLSecurityStrategy;
import io.ddd4j.extension.qlexpress.function.BuiltInFunctions;
import io.ddd4j.extension.qlexpress.function.NamedQLFunction;
import io.ddd4j.extension.qlexpress.model.QLExpressExecutionOptions;
import io.ddd4j.extension.qlexpress.runtime.DefaultQLExpressEngine;
import io.ddd4j.kit.lang.StrKit;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * {@link QLExpressEngine} 构建器。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class QLExpressEngineBuilder {

    /**
     * 构造引擎前按插入顺序登记的具名函数。
     */
    private final Map<String, NamedQLFunction> functions = new LinkedHashMap<>();
    /**
     * 是否注册框架提供的内置表达式函数。
     */
    private boolean builtInFunctions = true;
    /**
     * 初始化表达式执行器时是否允许访问非公开成员。
     */
    private boolean allowPrivateAccess;
    /**
     * 初始化执行器时是否开启表达式跟踪。
     */
    private boolean traceExpression;
    /**
     * 控制表达式可访问对象和行为的引擎安全策略。
     */
    private QLSecurityStrategy securityStrategy = QLSecurityStrategy.isolation();
    /**
     * 调用方未提供执行选项时采用的默认配置。
     */
    private QLExpressExecutionOptions defaultExecutionOptions = QLExpressExecutionOptions.defaults();

    /**
     * 启用或禁用内置函数。
     *
     * @param enabled 是否启用
     * @return 当前构建器
     */
    public QLExpressEngineBuilder builtInFunctions(boolean enabled) {
        this.builtInFunctions = enabled;
        return this;
    }

    /**
     * 配置私有成员访问。
     *
     * @param allowed 是否允许
     * @return 当前构建器
     */
    public QLExpressEngineBuilder allowPrivateAccess(boolean allowed) {
        this.allowPrivateAccess = allowed;
        return this;
    }

    /**
     * 配置表达式追踪。
     *
     * @param enabled 是否启用
     * @return 当前构建器
     */
    public QLExpressEngineBuilder traceExpression(boolean enabled) {
        this.traceExpression = enabled;
        return this;
    }

    /**
     * 配置执行安全策略。
     *
     * @param securityStrategy 安全策略
     * @return 当前构建器
     */
    public QLExpressEngineBuilder securityStrategy(QLSecurityStrategy securityStrategy) {
        this.securityStrategy = Objects.requireNonNull(securityStrategy, "securityStrategy 不能为空");
        return this;
    }

    /**
     * 配置默认执行选项。
     *
     * @param options 执行选项
     * @return 当前构建器
     */
    public QLExpressEngineBuilder defaultExecutionOptions(QLExpressExecutionOptions options) {
        this.defaultExecutionOptions = Objects.requireNonNull(options, "options 不能为空");
        return this;
    }

    /**
     * 注册构建时可用的自定义函数。
     *
     * @param function 自定义函数
     * @return 当前构建器
     */
    public QLExpressEngineBuilder function(NamedQLFunction function) {
        NamedQLFunction checked = Objects.requireNonNull(function, "function 不能为空");
        if (!StrKit.hasText(checked.name())) {
            throw new IllegalArgumentException("function.name 不能为空");
        }
        functions.put(checked.name(), checked);
        return this;
    }

    /**
     * 创建 QLExpress 引擎。
     *
     * @return QLExpress 引擎
     */
    public QLExpressEngine build() {
        Map<String, NamedQLFunction> initialFunctions = new LinkedHashMap<>();
        if (builtInFunctions) {
            BuiltInFunctions.all().forEach(function -> initialFunctions.put(function.name(), function));
        }
        initialFunctions.putAll(functions);

        InitOptions initOptions = InitOptions.builder()
                .securityStrategy(securityStrategy)
                .allowPrivateAccess(allowPrivateAccess)
                .traceExpression(traceExpression)
                .build();
        return new DefaultQLExpressEngine(initOptions, defaultExecutionOptions, initialFunctions);
    }
}
