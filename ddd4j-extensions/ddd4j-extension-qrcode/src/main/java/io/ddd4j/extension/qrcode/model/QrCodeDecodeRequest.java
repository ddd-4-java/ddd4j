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
package io.ddd4j.extension.qrcode.model;

import lombok.Builder;
import lombok.Getter;

import java.util.Arrays;
import java.util.Objects;

/**
 * 二维码解码请求。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
public final class QrCodeDecodeRequest {

    /**
     * 待解析的二维码图像数据。
     */
    private final byte[] bytes;

    /**
     * 从图像字节创建解码请求。
     *
     * @param bytes 图像字节
     */
    @Builder
    public QrCodeDecodeRequest(byte[] bytes) {
        this.bytes = Arrays.copyOf(Objects.requireNonNull(bytes, "bytes must not be null"), bytes.length);
    }

    /**
     * 从图像字节创建解码请求。
     *
     * @param bytes 图像字节
     * @return 解码请求
     */
    public static QrCodeDecodeRequest from(byte[] bytes) {
        return new QrCodeDecodeRequest(bytes);
    }
}
