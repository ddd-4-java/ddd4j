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

import io.ddd4j.extension.qrcode.command.GenerateQrCodeCommand;
import lombok.Builder;
import lombok.Getter;

/**
 * One correlated item in a non-atomic QR generation batch.
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
@Builder
public final class QrCodeBatchItem {

    /**
     * 关联批量请求项和对应生成结果的调用方标识。
     */
    private final String itemId;
    /**
     * 当前批量项目要执行的二维码生成命令。
     */
    private final GenerateQrCodeCommand command;
}
