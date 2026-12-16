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
package io.ddd4j.sample.domain.goods.model;

/**
 * 商品状态枚举。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public enum GoodsStatus {

    /**
     * 上架（在售）
     */
    ON_SALE,
    /**
     * 下架（停售）
     */
    OFF_SALE,
    /**
     * 草稿（未上架）
     */
    DRAFT,
    /**
     * 已删除（软删）
     */
    DELETED;

    /**
     * 根据商品审核、上下架和删除字段给出单规格商品接口的展示状态。
     *
     * @param goods 当前商品快照
     * @return 对外可见的商品状态
     */
    public static GoodsStatus of(GoodsSpu goods) {
        if (Integer.valueOf(1).equals(goods.getDeleted())) {
            return DELETED;
        }
        if ("DRAFT".equals(goods.getReviewState())) {
            return DRAFT;
        }
        return Integer.valueOf(1).equals(goods.getIsOnSale()) ? ON_SALE : OFF_SALE;
    }
}
