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
package io.ddd4j.data.external.region;

import lombok.extern.slf4j.Slf4j;

/**
 * http://www.mca.gov.cn/article/sj/xzqh/1980/201903/201903011447.html
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
public enum ProvinceEnum {

    /**
     * 北京市（110000）。
     */
    P110000("110000", "北京市"),
    /**
     * 天津市（120000）。
     */
    P120000("120000", "天津市"),
    /**
     * 河北省（130000）。
     */
    P130000("130000", "河北省"),
    /**
     * 山西省（140000）。
     */
    P140000("140000", "山西省"),
    /**
     * 内蒙古自治区（150000）。
     */
    P150000("150000", "内蒙古自治区"),
    /**
     * 辽宁省（210000）。
     */
    P210000("210000", "辽宁省"),
    /**
     * 吉林省（220000）。
     */
    P220000("220000", "吉林省"),
    /**
     * 黑龙江省（230000）。
     */
    P230000("230000", "黑龙江省"),
    /**
     * 上海市（310000）。
     */
    P310000("310000", "上海市"),
    /**
     * 江苏省（320000）。
     */
    P320000("320000", "江苏省"),
    /**
     * 浙江省（330000）。
     */
    P330000("330000", "浙江省"),
    /**
     * 安徽省（340000）。
     */
    P340000("340000", "安徽省"),
    /**
     * 福建省（350000）。
     */
    P350000("350000", "福建省"),
    /**
     * 江西省（360000）。
     */
    P360000("360000", "江西省"),
    /**
     * 山东省（370000）。
     */
    P370000("370000", "山东省"),
    /**
     * 河南省（410000）。
     */
    P410000("410000", "河南省"),
    /**
     * 湖北省（420000）。
     */
    P420000("420000", "湖北省"),
    /**
     * 湖南省（430000）。
     */
    P430000("430000", "湖南省"),
    /**
     * 广东省（440000）。
     */
    P440000("440000", "广东省"),
    /**
     * 广西壮族自治区（450000）。
     */
    P450000("450000", "广西壮族自治区"),
    /**
     * 海南省（460000）。
     */
    P460000("460000", "海南省"),
    /**
     * 重庆市（500000）。
     */
    P500000("500000", "重庆市"),
    /**
     * 四川省（510000）。
     */
    P510000("510000", "四川省"),
    /**
     * 贵州省（520000）。
     */
    P520000("520000", "贵州省"),
    /**
     * 云南省（530000）。
     */
    P530000("530000", "云南省"),
    /**
     * 西藏自治区（540000）。
     */
    P540000("540000", "西藏自治区"),
    /**
     * 陕西省（610000）。
     */
    P610000("610000", "陕西省"),
    /**
     * 甘肃省（620000）。
     */
    P620000("620000", "甘肃省"),
    /**
     * 青海省（630000）。
     */
    P630000("630000", "青海省"),
    /**
     * 宁夏回族自治区（640000）。
     */
    P640000("640000", "宁夏回族自治区"),
    /**
     * 新疆维吾尔自治区（650000）。
     */
    P650000("650000", "新疆维吾尔自治区"),
    /**
     * 台湾省（710000）。
     */
    P710000("710000", "台湾省"),
    /**
     * 香港特别行政区（810000）。
     */
    P810000("810000", "香港特别行政区"),
    /**
     * 澳门特别行政区（820000）。
     */
    P820000("820000", "澳门特别行政区"),

    /**
     * 未知行政区（999999）。
     */
    UK("999999", "未知行政区"),

    ;

    /**
     * 行政区划代码
     */
    private String code;
    /**
     * 单位名称
     */
    private String cname;

    /**
     * 构造函数
     *
     * @param code  行政区划代码
     * @param cname 省份名称
     */
    private ProvinceEnum(String code, String cname) {
        this.code = code;
        this.cname = cname;
    }

    /**
     * 根据行政区划代码获取省份枚举
     *
     * @param code 行政区划代码
     * @return 省份枚举
     */
    public static ProvinceEnum getByCode(String code) {
        for (ProvinceEnum region : ProvinceEnum.values()) {
            if (region.getCode().equalsIgnoreCase(code)) {
                return region;
            }
        }
        log.error("Cannot found ProvinceEnum with code '{}'.", code);
        return ProvinceEnum.UK;
    }

    /**
     * 根据中文名称获取省份枚举
     *
     * @param cn_name 中文名称
     * @return 省份枚举
     */
    public static ProvinceEnum getByCnName(String cn_name) {
        for (ProvinceEnum region : ProvinceEnum.values()) {
            if (region.getCname().equalsIgnoreCase(cn_name)) {
                return region;
            }
        }
        log.error("Cannot found ProvinceEnum with cn_name '{}'.", cn_name);
        return ProvinceEnum.UK;
    }

    /**
     * 返回行政区划代码。
     *
     * @return 行政区划代码
     */
    public String getCode() {
        return code;
    }

    /**
     * 返回省份中文名称。
     *
     * @return 省份中文名称
     */
    public String getCname() {
        return cname;
    }

}
