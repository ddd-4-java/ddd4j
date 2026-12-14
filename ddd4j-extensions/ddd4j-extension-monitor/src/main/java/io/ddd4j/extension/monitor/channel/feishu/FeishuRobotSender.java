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
package io.ddd4j.extension.monitor.channel.feishu;

import io.ddd4j.extension.monitor.Sender;
import io.ddd4j.kit.lang.JsonKit;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 飞书群机器人 {@link Sender} 适配器。
 *
 * <p>{@link #send(String)} 默认走 {@code msg_type=post}（富文本，能近似渲染 markdown）；
 * 如需文本/消息卡片等更丰富的协议层，请调用 {@code send(Map)} 直接传完整 JSON payload。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class FeishuRobotSender implements Sender {

    /**
     * 将消息请求发送到飞书自定义机器人的 HTTP 客户端。
     */
    private final FeishuClient client;

    /**
     * 配置飞书机器人消息接收地址。
     *
     * @param webhookUrl 飞书机器人 webhook 完整地址（含 hook token）
     * @param secret     加签密钥（无则置 null 或空字符串）
     */
    public FeishuRobotSender(String webhookUrl, String secret) {
        this.client = new FeishuClient(webhookUrl, secret);
    }

    /**
     * 暴露底层 HTTP 客户端，便于高级场景直接复用。
     *
     * @return 飞书 HTTP 客户端
     */
    public FeishuClient getClient() {
        return client;
    }

    /**
     * 通过当前适配器发出请求或消息。
     *
     * @param msg 已格式化为通道要求的字符串（通常为 markdown 或 JSON payload）
     */
    @Override
    public void send(String msg) {
        // 入参 msg 是 markdown 文本，这里包一层为标准 post 富文本结构：
        //   post 协议要求 content[0] 是富文本二维数组 [[ {tag: text, text: msg} ]]。
        Map<String, Object> textPara = new HashMap<>();
        textPara.put("tag", "text");
        textPara.put("text", msg);
        List<List<Map<String, Object>>> paragraphs = List.of(List.of(textPara));

        Map<String, Object> zhCn = new HashMap<>();
        zhCn.put("title", "");
        zhCn.put("content", paragraphs);

        Map<String, Object> postNode = new HashMap<>();
        postNode.put("zh_cn", zhCn);

        Map<String, Object> root = new HashMap<>();
        root.put("msg_type", "post");
        root.put("content", postNode);

        client.send(JsonKit.toJson(root));
    }

    /**
     * 飞书 post 富文本消息 JSON 字符串构造辅助结构，仅本类使用。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Data
    @NoArgsConstructor
    static class PostPayload {
        /**
         * 飞书富文本消息的正文结构。
         */
        private Map<String, Object> post;
    }
}
