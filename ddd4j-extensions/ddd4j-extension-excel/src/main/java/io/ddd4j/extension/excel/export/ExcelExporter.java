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
package io.ddd4j.extension.excel.export;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.builder.ExcelWriterBuilder;
import com.alibaba.excel.write.builder.ExcelWriterSheetBuilder;
import com.alibaba.excel.write.handler.WriteHandler;
import com.alibaba.excel.write.metadata.WriteSheet;
import com.alibaba.excel.write.metadata.style.WriteCellStyle;
import com.alibaba.excel.write.metadata.style.WriteFont;
import io.ddd4j.core.exception.BizRuntimeException;
import io.ddd4j.extension.excel.style.*;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;

/**
 * Excel 导出 facade（包级可见，对外由 {@code ExcelKit} 暴露）。
 *
 * <p>基于 easyexcel {@link EasyExcel} 链式 API，把样式策略链按 {@link WriteOptions} 装配，
 * 最终返回 {@code byte[]}（同步、内存聚合）。
 *
 * <p><b>容量建议</b>：单次 {@link #export(Class, List, WriteOptions)} 数据量建议 ≤ 5000 行。
 * 超出请改用 {@link com.alibaba.excel.ExcelWriter} + 多次 {@code writer.write(batch)} 分页写入
 * （由调用方控制）。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class ExcelExporter {

    /**
     * 限制调用方直接创建 <code>ExcelExporter</code> 实例。
     */
    private ExcelExporter() {
    }

    /**
     * 默认导出（DEFAULT 样式模板 + 自动列宽）。
     *
     * @param head 表头类
     * @param data 数据
     * @return xlsx 字节数组
     */
    public static byte[] export(Class<?> head, List<?> data) {
        return export(head, data, WriteOptions.defaults());
    }

    /**
     * 带选项的导出。
     *
     * @param head    表头类
     * @param data    数据
     * @param options 选项
     * @return xlsx 字节数组
     */
    public static byte[] export(Class<?> head, List<?> data, WriteOptions options) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ExcelWriterBuilder builder = EasyExcel.write(out, head);
            applyStyleHandlers(builder, options);

            ExcelWriterSheetBuilder sheetBuilder = builder.sheet(options.getSheetName());
            sheetBuilder.doWrite(Objects.isNull(data) ? Collections.emptyList() : data);
            return out.toByteArray();
        } catch (IOException e) {
            throw new BizRuntimeException(500, "excel.export.failed", e);
        }
    }

    /**
     * 多 Sheet 导出。
     *
     * @param headMap sheet 名 → 表头类
     * @param dataMap sheet 名 → 数据
     * @param options 共享样式选项
     * @return xlsx 字节数组
     */
    public static byte[] exportMultiSheet(Map<String, Class<?>> headMap,
                                          Map<String, List<?>> dataMap,
                                          WriteOptions options) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ExcelWriter writer = buildWriter(out, options)) {
            for (Map.Entry<String, Class<?>> entry : headMap.entrySet()) {
                String sheetName = entry.getKey();
                Class<?> head = entry.getValue();
                List<?> data = Objects.isNull(dataMap) ? null : dataMap.get(sheetName);
                WriteSheet sheet = EasyExcel.writerSheet(sheetName).head(head).build();
                writer.write(Objects.isNull(data) ? Collections.emptyList() : data, sheet);
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new BizRuntimeException(500, "excel.export.multisheet.failed", e);
        }
    }

    /**
     * 错误信息导出（单行单列）。
     *
     * @param message 错误消息
     * @return xlsx 字节数组
     */
    public static byte[] exportError(String message) {
        List<List<String>> head = new ArrayList<>();
        head.add(Collections.singletonList("文档生成失败"));
        List<List<Object>> content = new ArrayList<>();
        List<Object> row = new ArrayList<>();
        row.add(message);
        content.add(row);

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            EasyExcel.write(out)
                    .head(head)
                    .registerWriteHandler(new DefaultRowHeightStyleStrategy((short) 600))
                    .registerWriteHandler(buildErrorStyle())
                    .registerWriteHandler(new DefaultColumnWidthStyleStrategy())
                    .sheet("错误")
                    .doWrite(content);
            return out.toByteArray();
        } catch (IOException e) {
            throw new BizRuntimeException(500, "excel.export.error.failed", e);
        }
    }

    /**
     * 空模板导出（仅表头）。
     *
     * @param head 表头类
     * @return xlsx 字节数组
     */
    public static byte[] exportEmptyTemplate(Class<?> head) {
        return export(head, Collections.emptyList(), WriteOptions.defaults());
    }

    /**
     * 异常导出（自动提取根因消息）。
     *
     * @param throwable 异常
     * @return xlsx 字节数组
     */
    public static byte[] exportError(Throwable throwable) {
        return exportError(ExceptionUtils.getRootCauseMessage(throwable));
    }

    // ───────────────────── 内部装配 ─────────────────────

    /**
     * 注册样式、表头行高与选配的自动列宽等写入处理器。
     *
     * @param builder 待装配的 Excel 写入器构建器
     * @param options 当前工作簿的写入选项
     */
    private static void applyStyleHandlers(ExcelWriterBuilder builder, WriteOptions options) {
        // 样式（基于模板）
        builder.registerWriteHandler(new DefaultCellStyleStrategy(options.getStyleTemplate()));
        // 行高
        builder.registerWriteHandler(new DefaultRowHeightStyleStrategy(options.getHeaderRowHeight()));
        // 自动列宽
        if (options.isAutoSizeColumn()) {
            builder.registerWriteHandler(new DefaultColumnWidthStyleStrategy());
        }
        // 冻结表头
        if (options.isFreezeHeader()) {
            builder.registerWriteHandler(new FreezePaneStyleStrategy());
        }
        // 斑马线
        if (options.isAlternatingRow()) {
            builder.registerWriteHandler(new AlternatingRowStyleStrategy());
        }
        // 用户扩展
        for (WriteHandler h : options.getExtraHandlers()) {
            builder.registerWriteHandler(h);
        }
    }

    /**
     * 应用导出配置并创建写入内存流的 Excel 写入器。
     *
     * @param out     保存导出工作簿的输出流
     * @param options 应用于工作簿的导出选项
     * @return 装配完成的 Excel 写入器
     */
    private static ExcelWriter buildWriter(ByteArrayOutputStream out, WriteOptions options) {
        ExcelWriterBuilder builder = EasyExcel.write(out);
        applyStyleHandlers(builder, options);
        return builder.build();
    }

    /**
     * 为导入错误页构造以白底左对齐为主的单元格样式。
     *
     * @return 供错误页写入器注册的单元格样式策略
     */
    private static DefaultCellStyleStrategy buildErrorStyle() {
        // 错误页特殊样式：白底左对齐
        WriteCellStyle head = new WriteCellStyle();
        head.setFillForegroundColor(IndexedColors.WHITE.getIndex());
        head.setHorizontalAlignment(HorizontalAlignment.LEFT);
        WriteFont font = new WriteFont();
        font.setFontName("宋体");
        font.setFontHeightInPoints((short) 12);
        head.setWriteFont(font);

        WriteCellStyle content = new WriteCellStyle();
        content.setHorizontalAlignment(HorizontalAlignment.LEFT);
        return new DefaultCellStyleStrategy(head, content);
    }
}
