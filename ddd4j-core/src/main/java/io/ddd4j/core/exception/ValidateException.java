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
package io.ddd4j.core.exception;

import io.ddd4j.core.api.ApiCode;

import java.util.Map;
import java.util.StringJoiner;

/**
 * 校验异常，可用于控制业务异常流程，抛出后由统一异常增强类捕获，返回友好提示
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class ValidateException extends BizRuntimeException {
    /**
     * 字段到校验错误消息的映射。
     */
    private Map<String, String> errorMap;

    /**
     * 使用字段校验错误映射创建异常。
     *
     * @param errorMap 字段到错误消息的映射
     */
    public ValidateException(Map<String, String> errorMap) {
        super(ApiCode.BAD_REQUEST.getCode(), ApiCode.BAD_REQUEST.getDesc());
        this.errorMap = errorMap;
    }

    /**
     * 使用错误消息创建异常。
     *
     * @param errorMsg 错误消息
     */
    public ValidateException(String errorMsg) {
        super(ApiCode.BAD_REQUEST.getCode(), errorMsg);
    }

    /**
     * 把校验状态、错误消息和字段错误汇总为诊断文本。
     *
     * @return 当前校验异常的文本表示
     */
    public String toString() {
        return (new StringJoiner(", ", ValidateException.class.getSimpleName() + "[", "]")).add("code=" + this.getCode()).add("msg=" + this.getMessage()).add("errorMap=" + this.errorMap).toString();
    }

    /**
     * 获取字段校验错误映射。
     *
     * @return 字段到错误消息的映射
     */
    public Map<String, String> getErrorMap() {
        return this.errorMap;
    }
}
