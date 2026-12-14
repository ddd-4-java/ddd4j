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
package io.ddd4j.kit.lang;

import lombok.experimental.UtilityClass;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * 排名工具类（通用算法）。
 *
 * <p>提供基于排序键的排名计算能力，可用于排行榜、成绩排名、优先级队列等场景。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@UtilityClass
public class RankKit {

    /**
     * 根据指定字段进行排名，返回排名后的数据列表
     *
     * @param sortedList   已排序数据列表
     * @param type         分数相同时排名策略
     * @param keyExtractor 键提取器, 计算排名的字段
     * @param <T>          数据元素类型
     * @param <U>          键提取器产生的键类型
     * @return 排名后的列表
     */
    public static <T, U> List<RankModel<T>> rank(RankSortTypeEnum type, List<T> sortedList, Function<? super T, ? extends U>
            keyExtractor) {
        return rank(type, null, sortedList, keyExtractor);
    }

    /**
     * 根据指定字段进行排名，返回排名前top条数据
     *
     * @param sortedList   已排序数据列表
     * @param type         分数相同时排名策略
     * @param top          取前top名数据
     * @param keyExtractor 键提取器, 计算排名的字段
     * @param <T>          数据元素类型
     * @param <U>          键提取器产生的键类型
     * @return 排名后的列表
     */
    public static <T, U> List<RankModel<T>> rank(RankSortTypeEnum type, Integer top, List<T> sortedList, Function<? super T, ? extends U> keyExtractor) {
        switch (type) {
            case SAME_CONTINUOUS:
                return doRankSameContinuous(top, sortedList, keyExtractor);
            case SAME_NON_CONTINUOUS:
                return doRankSameNonContinuous(top, sortedList, keyExtractor);
            default:
                return doRankNatural(top, sortedList);
        }
    }

    /**
     * 相同键并列且之后可能跳过名次。
     *
     * @param <T>          被排名的元素类型
     * @param <U>          比较是否并列的排名键类型
     * @param top          要保留的名次上限，空值或非正数时不限制
     * @param sortedList   已排序且等待附加名次的记录
     * @param keyExtractor 提取用于判定并列的排名键
     * @return 含名次和原记录的排名列表
     */
    private static <T, U> List<RankModel<T>> doRankSameNonContinuous(Integer top, List<T> sortedList, Function<? super T, ? extends U> keyExtractor) {
        List<RankModel<T>> result = new ArrayList<>();
        int rankNumber = 0;
        int rowNumber = 1;
        U currentKey = null;
        for (T item : sortedList) {
            U loopKey = keyExtractor.apply(item);
            rankNumber = loopKey.equals(currentKey) ? rankNumber : rowNumber;
            if (Objects.nonNull(top) && top > 0 && rankNumber > top) {
                break;
            }
            result.add(new RankModel<>(rankNumber, item));
            currentKey = loopKey;
            rowNumber = rowNumber + 1;
        }
        return result;
    }

    /**
     * 相同键并列且之后连续计名次。
     *
     * @param <T>          被排名的元素类型
     * @param <U>          比较是否并列的排名键类型
     * @param top          要保留的名次上限，空值或非正数时不限制
     * @param sortedList   已排序且等待附加名次的记录
     * @param keyExtractor 提取用于判定并列的排名键
     * @return 含名次和原记录的排名列表
     */
    private static <T, U> List<RankModel<T>> doRankSameContinuous(Integer top, List<T> sortedList, Function<? super T, ? extends U> keyExtractor) {
        List<RankModel<T>> result = new ArrayList<>();
        int rankNumber = 0;
        U currentKey = null;
        for (T item : sortedList) {
            U loopKey = keyExtractor.apply(item);
            rankNumber = loopKey.equals(currentKey) ? rankNumber : rankNumber + 1;
            if (Objects.nonNull(top) && top > 0 && rankNumber > top) {
                break;
            }
            result.add(new RankModel<>(rankNumber, item));
            currentKey = loopKey;
        }
        return result;
    }

    /**
     * 按列表顺序逐行计名次。
     *
     * @param <T>        被排名的元素类型
     * @param top        要保留的名次上限，空值或非正数时不限制
     * @param sortedList 已排序且等待附加名次的记录
     * @return 含名次和原记录的排名列表
     */
    private static <T> List<RankModel<T>> doRankNatural(Integer top, List<T> sortedList) {
        List<RankModel<T>> result = new ArrayList<>();
        int rankNumber = 1;
        for (T item : sortedList) {
            if (Objects.nonNull(top) && top > 0 && rankNumber > top) {
                break;
            }
            result.add(new RankModel<>(rankNumber, item));
            rankNumber = rankNumber + 1;
        }
        return result;
    }

    /**
     * 排名实体模型
     *
     * @param <T> 排名项的数据类型
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    public static class RankModel<T> {
        /**
         * 排名
         */
        private Integer rank;

        /**
         * 数据对象
         */
        private T data;

        /**
         * 创建空排序项。
         */
        public RankModel() {
        }

        /**
         * 创建包含排序值和数据的排序项。
         *
         * @param rank 排序值
         * @param data 关联数据
         */
        public RankModel(Integer rank, T data) {
            this.rank = rank;
            this.data = data;
        }

        /**
         * 获取排序值。
         *
         * @return 排序值
         */
        public Integer getRank() {
            return rank;
        }

        /**
         * 设置排序值。
         *
         * @param rank 排序值
         */
        public void setRank(Integer rank) {
            this.rank = rank;
        }

        /**
         * 获取关联数据。
         *
         * @return 关联数据
         */
        public T getData() {
            return data;
        }

        /**
         * 设置关联数据。
         *
         * @param data 关联数据
         */
        public void setData(T data) {
            this.data = data;
        }
    }

}
