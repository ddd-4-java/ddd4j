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
package io.ddd4j.extension.qrcode.batch;

import lombok.Getter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ordered, non-atomic batch result.
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
public final class QrCodeBatchResult {

    /**
     * 按批量执行结果保留的逐项生成结果。
     */
    private final List<QrCodeBatchItemResult> items;

    /**
     * 按输入顺序保存批量项目结果。
     *
     * @param items 批量项目结果
     */
    public QrCodeBatchResult(List<QrCodeBatchItemResult> items) {
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
    }

    /**
     * 统计成功项目。
     *
     * @return 成功数量
     */
    public long successCount() {
        return items.stream().filter(QrCodeBatchItemResult::isSuccess).count();
    }

    /**
     * 统计失败项目。
     *
     * @return 失败数量
     */
    public long failureCount() {
        return items.size() - successCount();
    }
}
