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
package io.ddd4j.data.mybatisplus.repository.impl;

import lombok.val;
import java.util.Collections;
import com.google.common.collect.ImmutableList;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.toolkit.SqlHelper;
import io.ddd4j.annotation.orm.*;
import io.ddd4j.core.api.Page;
import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.cqrs.query.QueryOrder;
import io.ddd4j.core.cqrs.query.QueryProjection;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.metadata.DomainModelHelper;
import io.ddd4j.core.ddd.model.metadata.DomainModelInfo;
import io.ddd4j.core.ddd.repository.AbstractAggregateRepository;
import io.ddd4j.data.mybatisplus.repository.AggregateBatchFillHandler;
import io.ddd4j.data.mybatisplus.repository.MapperSession;
import io.ddd4j.data.mybatisplus.repository.MybatisAggregateRepository;
import io.ddd4j.kit.lang.BeanKit;
import io.ddd4j.kit.lang.StrKit;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.reflect.FieldUtils;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.exceptions.PersistenceException;
import org.apache.ibatis.executor.BatchResult;

import java.io.Serializable;
import java.lang.reflect.Field;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * MyBatis-Plus 聚合仓储：组合 Mapper，负责领域映射、查询翻译和业务字段填充。
 *
 * <p>业务仓储可通过 {@link BaseRepositoryImpl} 接入，
 * 原生 PO CRUD 使用 {@link #getBaseMapper()}。
 * 领域批量方法委托 {@link BaseMapper} 集合 API，不再继承面向 PO 的 Repository。
 * 批量会话及事务行为遵循组件实现，本类不声明自动加入调用方事务。</p>
 *
 * @param <MP> Mapper 类型
 * @param <M>  聚合根类型，必须使用同一个 ID 类型
 * @param <P>  持久化对象类型
 * @param <Q>  领域查询类型
 * @param <ID> 聚合根标识类型
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Slf4j
@SuppressWarnings("unchecked")
public abstract class AbstractMybatisAggregateRepository<MP extends BaseMapper<P>, M extends AggregateRoot<ID>, P, Q extends Query<M>, ID extends Serializable>
        extends AbstractAggregateRepository<M, P, Q, ID>
        implements MybatisAggregateRepository<MP, M, P, Q, ID> {

    /**
     * MyBatis-Plus Mapper 实例（无 Spring 注入，业务方通过 {@code setBaseMapper(...)} 或构造器手动注入）。
     * 对应 MyBatis-Plus {@code CrudRepository.@Autowired M baseMapper} 的非 Spring 版本。
     */
    protected MP baseMapper;

    /**
     * 可选的批量聚合填充处理器；为空时保留历史空实现。
     */
    private AggregateBatchFillHandler<M> batchFillHandler;
    /**
     * 单批最大聚合数量，默认限制为 100，防止无界关联查询。
     */
    private int fillBatchSize = 100;

    /**
     * Domain Model 元数据（充血查询翻译：Domain 字段名 → PO 列名）。
     * 由 {@link DomainModelHelper} 缓存。
     */
    private DomainModelInfo<M> domainModelInfo;

    /**
     * PO 元数据（auto-fill、bizKey、tenantId、tableLogic 等），委托 MP {@code TableInfoHelper}。
     */
    private TableInfo tableInfo;

    /**
     * 创建 MyBatis-Plus 聚合仓库。
     *
     */
    protected AbstractMybatisAggregateRepository() {
        this(Scope.GLOBAL);
    }

    /**
     * 选择业务全局仓储或严格限制通用操作的专用仓储。
     *
     * @param scope 注册与操作范围
     */
    protected AbstractMybatisAggregateRepository(Scope scope) {
        super(scope);
        configureTable();
    }

    /**
     * 创建 MyBatis-Plus 聚合仓库。
     *
     * @param baseMapper MyBatis-Plus 映射器
     */
    protected AbstractMybatisAggregateRepository(MP baseMapper) {
        this();
        setBaseMapper(baseMapper);
    }

    /**
     * 创建 MyBatis-Plus 聚合仓库。
     *
     * @param baseMapper             MyBatis-Plus 映射器
     * @param modelClass             聚合根模型类型
     * @param persistenceObjectClass 持久化对象类型
     */
    protected AbstractMybatisAggregateRepository(MP baseMapper, Class<M> modelClass, Class<P> persistenceObjectClass) {
        super(Scope.GLOBAL, modelClass, persistenceObjectClass);
        configureTable();
        setBaseMapper(baseMapper);
    }

    /**
     * 将驼峰属性名转换为下划线列名。
     *
     * @param camel 待转换的驼峰名称
     * @return 下划线命名的属性
     */
    private static String toUnderline(String camel) {
        if (StrKit.isEmpty(camel)) {
            return camel;
        }
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i < camel.length(); i++) {
            char c = camel.charAt(i);
            if (i > 0 && Character.isUpperCase(c)) {
                buf.append('_');
            }
            buf.append(Character.toLowerCase(c));
        }
        return buf.toString();
    }

    /**
     * 拒绝空业务键，防止把空值误当成数据库查询条件。
     *
     * @param key 用于定位记录的业务键
     */
    private static void requireBusinessKey(Serializable key) {
        if (Objects.isNull(key) || key instanceof String && !StrKit.hasText((String) key)) {
            throw new IllegalArgumentException("业务key不能为null或空白");
        }
    }

    /**
     * Mapper 专属列映射由 MyBatis-Plus 的 TableInfo 决定。
     */
    private void configureTable() {
        // PO 元数据（auto-fill、bizKey、tenantId、tableLogic 等，委托给 MP TableInfoHelper）
        this.tableInfo = resolveTableInfo(persistenceObjectClass);
        // 充血查询 Domain→PO 字段映射元数据（缓存于 DomainModelHelper，零框架依赖）
        this.domainModelInfo = DomainModelHelper.getModelInfo(modelClass, persistenceObjectClass, poProperty -> {
            if (Objects.nonNull(tableInfo)) {
                if (Objects.equals(poProperty, tableInfo.getKeyProperty())) {
                    return tableInfo.getKeyColumn();
                }
                for (TableFieldInfo tfi : tableInfo.getFieldList()) {
                    if (tfi.getProperty().equals(poProperty)) {
                        return tfi.getColumn();
                    }
                }
            }
            return null;
        });
    }

    /**
     * 获取或初始化 PO 元数据。
     *
     * <p>Spring/Quarkus 的 Mapper 扫描通常会提前初始化 {@link TableInfo}；
     * 手动构造 Repository 或在轻量运行时中使用时没有该前置步骤，因此这里
     * 以独立 MyBatis 配置完成兜底初始化。之后接入真实 Configuration 时，
     * MyBatis-Plus 会按其自身规则重新绑定元数据。
     *
     * @param type 持久化实体类型
     * @return 对应实体的 MyBatis 表元数据
     */
    private TableInfo resolveTableInfo(Class<P> type) {
        if (Objects.isNull(type)) {
            return null;
        }
        TableInfo resolved = TableInfoHelper.getTableInfo(type);
        if (Objects.nonNull(resolved)) {
            return resolved;
        }
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, type.getName());
        assistant.setCurrentNamespace(type.getName());
        return TableInfoHelper.initTableInfo(assistant, type);
    }

    /**
     * 返回当前仓储持有的 Mapper；原生 PO 操作直接使用该组件。
     *
     * @return MyBatis-Plus Mapper
     */
    public MP getBaseMapper() {
        requireBusinessCrud();
        if (Objects.isNull(this.baseMapper)) {
            throw new IllegalStateException(
                    "baseMapper must not be null — call setBaseMapper() or pass mapper to constructor");
        }
        return this.baseMapper;
    }

    /**
     * 注入宿主管理的 Mapper 后，充血模型和查询才能使用本仓储。
     *
     * @param baseMapper 业务映射器
     */
    public final void setBaseMapper(MP baseMapper) {
        requireBusinessCrud();
        this.baseMapper = Objects.requireNonNull(baseMapper, "baseMapper");
        registerToRegistry();
    }

    /**
     * 配置可选的批量聚合填充处理器及最大批次大小。
     *
     * @param handler       实际批量加载与填充逻辑
     * @param fillBatchSize 单批最大数量，必须为正数
     */
    public void setBatchFillHandler(AggregateBatchFillHandler<M> handler, int fillBatchSize) {
        this.batchFillHandler = Objects.requireNonNull(handler, "batchFillHandler must not be null");
        if (fillBatchSize <= 0) {
            throw new IllegalArgumentException("fillBatchSize must be positive");
        }
        this.fillBatchSize = fillBatchSize;
    }

    /**
     * Domain Model 元数据访问器（充血查询翻译：Domain 字段 → PO 列名）。
     * 缓存于 {@link DomainModelHelper}。
     *
     * @return 领域模型属性映射信息
     */
    protected DomainModelInfo<M> domainModelInfo() {
        return Objects.requireNonNull(domainModelInfo, "domainModelInfo must not be null");
    }

    /**
     * PO 元数据访问器（委托 MP {@code TableInfoHelper}），用于 auto-fill、bizKey、tenantId、tableLogic 等。
     *
     * @return MyBatis-Plus 表元信息
     */
    protected TableInfo tableInfo() {
        return Objects.requireNonNull(tableInfo, "tableInfo must not be null");
    }

    /**
     * 充血查询字段翻译：Domain 字段名 → PO 数据库列名。
     *
     * <p>翻译优先级链：
     * <ol>
     *   <li>查 {@link DomainModelInfo}（{@code @DomainField} 注解 + 默认约定）→ 用列名</li>
     *   <li>fallback：直接驼峰转下划线（保持向后兼容）</li>
     * </ol>
     *
     * @param property 领域属性或持久化属性
     * @return 持久化字段或列名
     */
    protected String translateProperty(String property) {
        if (StrKit.isEmpty(property)) {
            return property;
        }
        String column = domainModelInfo().getPoColumn(property);
        if (Objects.nonNull(column)) {
            return column;
        }
        return toUnderline(property);
    }

    /**
     * 按属性空间翻译查询条件，并校验 Query 绑定的 Domain/PO 类型。
     *
     * @param condition 查询条件
     * @return 持久化字段或列名
     */
    protected String translateProperty(LambdaCondition condition) {
        Objects.requireNonNull(condition, "condition must not be null");
        condition.propertyRef().requireCompatible(modelClass, persistenceObjectClass);
        if (condition.propertyRef().isPersistence()) {
            return persistenceColumn(condition.property());
        }
        return translateProperty(condition.property());
    }

    // ========================= MyBatis-Plus 原生 Wrapper API（CQRS 查询优势） =========================
    // 仅保留增加租户/系统条件的业务入口；其他 Wrapper 直接使用 MyBatis-Plus。

    /**
     * 按持久化映射解析领域属性对应的 SQL 列。
     *
     * @param property 用于定位 SQL 列的 Java 属性名
     * @return 持久化列名称
     */
    private String persistenceColumn(String property) {
        TableInfo persistenceTableInfo = tableInfo();
        if (Objects.equals(property, persistenceTableInfo.getKeyProperty())) {
            return persistenceTableInfo.getKeyColumn();
        }
        return persistenceTableInfo.getFieldList().stream()
                .filter(fieldInfo -> Objects.equals(property, fieldInfo.getProperty()))
                .map(TableFieldInfo::getColumn)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Persistence property " + property
                        + " does not exist on " + persistenceObjectClass.getName()));
    }

    /**
     * 创建带租户/系统隔离的 {@link QueryWrapper}（CQRS 读侧复杂查询入口）。
     *
     * <pre>{@code
     * QueryWrapper<UserPO> wrapper = repo.queryWrapper()
     *     .select("id", "name", "phone")
     *     .eq("status", "ACTIVE")
     *     .like("name", "张")
     *     .ge("create_time", startTime)
     *     .orderByDesc("create_time")
     *     .last("LIMIT 10");
     * List<UserPO> list = repo.getBaseMapper().selectList(wrapper);
     * }</pre>
     *
     * @return 已注入租户/系统条件的 QueryWrapper
     */
    public QueryWrapper<P> queryWrapper() {
        requireBusinessCrud();
        return getDefaultWrapper(false);
    }

    /**
     * 创建带租户/系统隔离的 {@link QueryWrapper}（忽略租户隔离）。
     *
     * @return 已注入系统条件但忽略租户的 QueryWrapper
     */
    public QueryWrapper<P> queryWrapperIgnoreTenant() {
        requireBusinessCrud();
        return getDefaultWrapper(true);
    }

    /**
     * 批量插入聚合根，并将生成的主键和填充字段回写到原对象。
     *
     * @param aggregates 聚合根集合；null 或空集合不执行 SQL
     * @return 按输入顺序排列的原聚合根
     */
    @Override
    public List<M> saveBatch(Collection<M> aggregates) {
        requireBusinessCrud();
        List<M> models = batchModels(aggregates);
        if (models.isEmpty()) {
            return models;
        }
        if (usesManualTransaction()) {
            return MybatisAggregateRepository.super.saveBatch(models);
        }
        List<P> values = models.stream().map(this::toPersistenceObject).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        values.forEach(this::insertFill);
        affectedRows(getBaseMapper().insert(values));
        completeBatch(values, models);
        return models;
    }

    /**
     * 批量按 ID 更新；不存在的记录不插入。
     *
     * @param aggregates 待更新聚合根
     * @return JDBC 影响行数；SUCCESS_NO_INFO 按一条成功语句计数
     */
    @Override
    public int updateBatchById(Collection<M> aggregates) {
        requireBusinessCrud();
        List<M> models = batchModels(aggregates);
        if (models.isEmpty()) {
            return 0;
        }
        if (usesManualTransaction()) {
            return MybatisAggregateRepository.super.updateBatchById(models);
        }
        List<P> values = models.stream().map(this::toPersistenceObject).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        values.forEach(this::updateFill);
        int count = affectedRows(getBaseMapper().updateById(values));
        completeBatch(values, models);
        return count;
    }

    // 集合 Mapper 会另开批处理会话。裸手动事务需复用当前 Mapper，提交与回滚由宿主决定。

    /**
     * 批量保存或更新；主键识别与批量执行由 Mapper 负责。
     *
     * @param aggregates 待保存聚合根
     * @return JDBC 影响行数；SUCCESS_NO_INFO 按一条成功语句计数
     */
    @Override
    public int insertOrUpdateBatch(Collection<M> aggregates) {
        requireBusinessCrud();
        List<M> models = batchModels(aggregates);
        if (models.isEmpty()) {
            return 0;
        }
        if (usesManualTransaction()) {
            return MybatisAggregateRepository.super.insertOrUpdateBatch(models);
        }
        List<P> values = models.stream().map(this::toPersistenceObject).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        // 沿用单个聚合保存的业务填充规则；不重新实现组件的主键读取或批量执行。
        for (int i = 0; i < models.size(); i++) {
            if (shouldInsert(models.get(i))) {
                insertFill(values.get(i));
            } else {
                updateFill(values.get(i));
            }
        }
        int count = affectedRows(getBaseMapper().insertOrUpdate(values));
        completeBatch(values, models);
        return count;
    }

    /**
     * 判断写入是否应继续使用当前手动提交的会话。
     *
     * @return 当前会话由调用方手动提交时为 {@code true}
     */
    private boolean usesManualTransaction() {
        return MapperSession.usesManualTransaction(getBaseMapper());
    }

    /**
     * 将批量写入输入整理为支持位置对应的列表。
     *
     * @param aggregates 本次批量写入的聚合对象
     * @return 当前批次的聚合对象列表
     */
    private List<M> batchModels(Collection<? extends M> aggregates) {
        if (Objects.isNull(aggregates)) {
            return Collections.emptyList();
        }
        // 在任何查询或写入前验证全部元素，避免半途才遇到非法输入。
        return ImmutableList.copyOf(aggregates);
    }

    /**
     * 把持久化对象中的生成值回填到对应的领域模型。
     *
     * @param values 批量操作所用的持久化对象列表
     * @param models 本次写入或查询对应的领域模型列表
     */
    private void completeBatch(List<P> values, List<M> models) {
        // 组件批量写入使用独立会话，清除原会话缓存以保证下一次查询可见。
        MapperSession.current(getBaseMapper()).clearCache();
        for (int i = 0; i < values.size(); i++) {
            BeanKit.copy(toModel(values.get(i)), models.get(i));
        }
    }

    /**
     * 汇总底层批处理结果中的受影响行数。
     *
     * @param results MyBatis 批处理返回的结果集合
     * @return 本次批量写入影响的行数
     */
    private int affectedRows(List<BatchResult> results) {
        int total = 0;
        // SqlHelper.retBool 只有布尔结果；领域接口需要计数并接受未命中更新的 0。
        for (BatchResult result : results) {
            for (int count : result.getUpdateCounts()) {
                if (count == Statement.SUCCESS_NO_INFO) {
                    total = Math.addExact(total, 1);
                } else if (count < 0) {
                    throw new PersistenceException("Batch statement failed: " + count);
                } else {
                    total = Math.addExact(total, count);
                }
            }
        }
        return total;
    }

    /**
     * 按主键读取领域对象或持久化记录。
     *
     * <p>MyBatis 实现调用 <code>Optional.empty()</code>。</p>
     *
     * @param id 聚合根标识
     * @return 根据执行路径返回<code>Optional.empty()</code>、<code>Optional.of(toModel(persistenceObject))</code>
     */
    @Override
    public Optional<M> findById(ID id) {
        requireBusinessCrud();
        if (Objects.isNull(id)) {
            return Optional.empty();
        }
        P persistenceObject = getBaseMapper().selectById(id);
        if (Objects.isNull(persistenceObject)) {
            return Optional.empty();
        }
        return Optional.of(toModel(persistenceObject));
    }

    /**
     * 检查指定主键是否存在。
     *
     * <p>MyBatis 实现调用 <code>getBaseMapper().selectById(id)</code>。</p>
     *
     * @param id 聚合根标识
     * @return 实际返回<code>Objects.nonNull(id) &amp;&amp; Objects.nonNull(getBaseMapper().selectById(id))</code>
     */
    @Override
    public boolean existsById(ID id) {
        requireBusinessCrud();
        return Objects.nonNull(id) && Objects.nonNull(getBaseMapper().selectById(id));
    }

    /**
     * 插入新聚合并回填生成字段。已有聚合通过 updateById 或 saveOrUpdate 写入。
     *
     * @param aggregate 待持久化的聚合
     * @return 带主键的新聚合
     */
    @Override
    public M save(M aggregate) {
        requireBusinessCrud();
        Objects.requireNonNull(aggregate, "aggregate");
        P row = toPersistenceObject(aggregate);
        insertFill(row);
        getBaseMapper().insert(row);
        BeanKit.copy(toModel(row), aggregate);
        return aggregate;
    }

    /**
     * 使用当前 Mapper 的主键策略保存或更新。
     *
     * @param aggregate 待持久化的聚合
     * @return 按标识保存后的聚合
     */
    @Override
    public M insertOrUpdate(M aggregate) {
        requireBusinessCrud();
        Objects.requireNonNull(aggregate, "aggregate");
        return shouldInsert(aggregate) ? save(aggregate) : updateById(aggregate);
    }

    /**
     * 仅按主键更新（不插入），对齐 {@code BaseMapper.updateById}。
     *
     * @param aggregate 待写入的聚合
     * @return 更新后的聚合
     */
    @Override
    public M updateById(M aggregate) {
        requireBusinessCrud();
        Objects.requireNonNull(aggregate, "aggregate");
        if (Objects.isNull(aggregate.id())) {
            return null;
        }
        P row = toPersistenceObject(aggregate);
        updateFill(row);
        if (getBaseMapper().updateById(row) == 0) {
            return null;
        }
        BeanKit.copy(toModel(row), aggregate);
        return aggregate;
    }

    /**
     * 按主键删除记录。
     *
     * <p>MyBatis 实现调用 <code>getBaseMapper().deleteById(id)</code>。</p>
     *
     * @param id 聚合根标识
     */
    @Override
    public void deleteById(ID id) {
        requireBusinessCrud();
        removeById(id);
    }

    /**
     * 按标识删除当前仓储可见的记录。
     *
     * @param id 要定位的主键
     * @return 实际删除了记录时为 {@code true}
     */
    @Override
    public boolean removeById(ID id) {
        requireBusinessCrud();
        return Objects.nonNull(id) && getBaseMapper().deleteById(id) > 0;
    }

    /**
     * 批量读取指定主键对应的可见聚合。
     *
     * @param ids 待处理的主键集合
     * @return 与输入标识匹配的聚合
     */
    @Override
    public List<M> findByIds(Collection<ID> ids) {
        requireBusinessCrud();
        if (Objects.isNull(ids) || ids.isEmpty()) {
            return ImmutableList.of();
        }
        return getBaseMapper().selectByIds(ids).stream().map(this::toModel).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * 批量删除指定标识对应的记录。
     *
     * @param ids 待处理的主键集合
     * @return 实际影响的行数
     */
    @Override
    public int deleteByIds(Collection<ID> ids) {
        requireBusinessCrud();
        return Objects.isNull(ids) || ids.isEmpty() ? 0 : getBaseMapper().deleteByIds(ids);
    }

    /**
     * 判断聚合根是否需要插入。
     *
     * @param aggregate 聚合根
     * @return 是否需要插入
     */
    protected boolean shouldInsert(M aggregate) {
        Serializable id = aggregate.id();
        return Objects.isNull(id) || Objects.isNull(getBaseMapper().selectById(id));
    }

    /**
     * 读取满足条件的第一条记录。
     *
     * <p>MyBatis 实现调用 <code>getDefaultWrapper(false)</code>。</p>
     *
     * @return 第一个匹配条件的结果
     */
    @Override
    public Optional<M> findFirst() {
        requireBusinessCrud();
        QueryWrapper<P> wrapper = getDefaultWrapper(false);
        wrapper.last("LIMIT 1");
        List<P> persistenceObjects = getBaseMapper().selectList(wrapper);
        if (persistenceObjects.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(toModel(persistenceObjects.get(0)));
    }

    /**
     * 查询存储中符合条件的记录。
     *
     * <p>MyBatis 实现调用 <code>convert(getBaseMapper().selectList(getDefaultWrapper(false)))</code>。</p>
     *
     * @return 满足条件的结果列表
     */
    @Override
    public List<M> findAll() {
        requireBusinessCrud();
        return convert(getBaseMapper().selectList(getDefaultWrapper(false)));
    }

    /**
     * 统计符合查询范围的数据数量。
     *
     * <p>MyBatis 实现调用 <code>getBaseMapper().selectCount(getDefaultWrapper(false))</code>。</p>
     *
     * @return 满足筛选条件的记录数量
     */
    @Override
    public long count() {
        requireBusinessCrud();
        Long count = getBaseMapper().selectCount(getDefaultWrapper(false));
        return Objects.nonNull(count) ? count : 0L;
    }

    /**
     * 根据分页参数和查询条件读取结果。
     *
     * <p>MyBatis 实现调用 <code>getBaseWrapper(query)</code>。</p>
     *
     * @param query 查询条件
     * @return 实际返回<code>page</code>
     */
    @Override
    public Page<M> page(Query<M> query) {
        requireBusinessCrud();
        query.requireEntityQuery();
        QueryWrapper<P> wrapper = getBaseWrapper(query);
        if (query.getSize() < 0) {
            List<M> records = convert(getBaseMapper().selectList(wrapper));
            Page<M> page = Page.succeed(records, records.size(), 1, records.size());
            fillIfNecessary(query, records);
            return page;
        }

        long current = query.getCurrent() < 1 ? 1 : query.getCurrent();
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<P> mybatisPage =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(current, query.getSize());
        IPage<P> result = getBaseMapper().selectPage(mybatisPage, wrapper);
        List<M> records = convert(result.getRecords());
        Page<M> page = Page.succeed(records, result.getTotal(), query.getCurrent(), query.getSize());
        fillIfNecessary(query, records);
        return page;
    }

    /**
     * 统计符合查询范围的数据数量。
     *
     * <p>保留业务仓储的可见范围，按匹配行计数。</p>
     *
     * @param query 查询条件
     * @return 满足筛选条件的记录数量
     */
    @Override
    public long count(Query<M> query) {
        requireBusinessCrud();
        // 统计筛选后的行数，多列投影不能作为 COUNT 的参数。
        Long count = getBaseMapper().selectCount(filteredWrapper(query).select("*"));
        return Objects.nonNull(count) ? count : 0L;
    }

    /**
     * 读取满足条件的第一条记录。
     *
     * <p>MyBatis 实现调用 <code>getBaseWrapper(query)</code>。</p>
     *
     * @param query 查询条件
     * @return 第一个匹配条件的结果
     */
    @Override
    public Optional<M> findFirst(Query<M> query) {
        requireBusinessCrud();
        query.requireEntityQuery();
        QueryWrapper<P> wrapper = getBaseWrapper(query);
        wrapper.last("LIMIT 1");
        List<P> persistenceObjects = getBaseMapper().selectList(wrapper);
        if (persistenceObjects.isEmpty()) {
            return Optional.empty();
        }
        M model = toModel(persistenceObjects.get(0));
        if (query.shouldFill()) {
            fill(query, model);
        }
        return Optional.of(model);
    }

    /**
     * 按查询条件读取记录列表。
     *
     * <p>MyBatis 实现调用 <code>convert(getBaseMapper().selectList(getBaseWrapper(query)))</code>。</p>
     *
     * @param query 查询条件
     * @return 满足条件的结果列表
     */
    @Override
    public List<M> findList(Query<M> query) {
        requireBusinessCrud();
        query.requireEntityQuery();
        List<M> models = convert(getBaseMapper().selectList(getBaseWrapper(query)));
        fillIfNecessary(query, models);
        return models;
    }

    /**
     * 按条件查询 Map 列表（对应 {@code selectMaps(Wrapper)}）。
     *
     * <p>MyBatis 实现调用 <code>getBaseMapper().selectMaps(getBaseWrapper(query))</code>。</p>
     *
     * @param query 查询条件
     * @return 实际返回<code>getBaseMapper().selectMaps(getBaseWrapper(query))</code>
     */
    @Override
    public List<Map<String, Object>> maps(Query<M> query) {
        requireBusinessCrud();
        val rows = getBaseMapper().selectMaps(getBaseWrapper(query));
        if (!query.hasProjections()) {
            return rows;
        }
        val projections = query.getProjections();
        return rows.stream().map(row -> QueryProjection.namedRow(projections, row)).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * 更新已经存在的记录。
     *
     * <p>MyBatis 实现调用 <code>toPersistenceObject(modelClass.cast(aggregate))</code>。</p>
     *
     * @param aggregate 待处理聚合根
     * @param query     查询条件
     * @return 实际返回<code>updated</code>
     */
    @Override
    public boolean update(AggregateRoot<?> aggregate, Query<M> query) {
        requireBusinessCrud();
        Objects.requireNonNull(aggregate, "aggregate must not be null");
        P persistenceObject = toPersistenceObject(modelClass.cast(aggregate));
        updateFill(persistenceObject);
        boolean updated = SqlHelper.retBool(getBaseMapper().update(persistenceObject, filteredWrapper(query)));
        if (updated) {
            copyUpdatedPersistenceObject(persistenceObject, aggregate);
        }
        return updated;
    }

    /**
     * 删除匹配查询条件的记录。
     *
     * <p>按业务仓储的可见范围删除，排除排序条件。</p>
     *
     * @param query 查询条件
     * @return 至少删除一行时返回 true
     */
    @Override
    public boolean deleteByQuery(Query<M> query) {
        requireBusinessCrud();
        return SqlHelper.retBool(getBaseMapper().delete(filteredWrapper(query)));
    }

    /**
     * 按业务键更新聚合根。
     *
     * @param model 聚合根模型
     * @return 是否更新成功
     */
    public boolean updateByKey(M model) {
        requireBusinessCrud();
        P persistenceObject = toPersistenceObject(model);
        String key = getKeyValue(persistenceObject);
        if (Objects.isNull(key) || !StrKit.hasText(key)) {
            throw new IllegalArgumentException("当前entity实体业务key字段为null，无法适用当前方法更新！");
        }
        updateFill(persistenceObject);
        return SqlHelper.retBool(getBaseMapper().update(persistenceObject, getKeyWrapper(key)));
    }

    /**
     * 按业务键批量更新；每次写入均使用业务键 Wrapper 和现有更新填充。
     *
     * <p>本方法只负责持久化编排，不承诺跨语句原子性；调用方需要整批原子时必须
     * 在应用服务事务中调用，任一更新失败会返回 false。</p>
     *
     * @param models 待更新聚合，最多 100 条
     * @return 全部更新成功时为 true；空集合或存在未命中时为 false
     */
    public boolean updateByKey(Collection<? extends M> models) {
        requireBusinessCrud();
        List<M> batch = batchModels(models);
        if (batch.isEmpty()) {
            return false;
        }
        if (batch.size() >= 100) {
            throw new IllegalArgumentException("批量更新的业务key不能大于100");
        }
        List<P> values = batch.stream().map(this::toPersistenceObject).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        boolean updated = true;
        for (P persistenceObject : values) {
            String key = getKeyValue(persistenceObject);
            if (Objects.isNull(key) || !StrKit.hasText(key)) {
                throw new IllegalArgumentException("当前entity实体业务key字段为null，无法适用当前方法更新！");
            }
            updateFill(persistenceObject);
            updated = SqlHelper.retBool(getBaseMapper().update(persistenceObject, getKeyWrapper(key))) && updated;
        }
        if (updated) {
            completeBatch(values, batch);
        }
        return updated;
    }

    /**
     * 按业务键删除，保留业务键 Wrapper 中的租户与系统条件。
     *
     * @param key 业务键，不能为 null 或空白字符串
     * @return 删除影响记录数大于零时为 true
     */
    public boolean deleteByKey(Serializable key) {
        requireBusinessCrud();
        requireBusinessKey(key);
        return SqlHelper.retBool(getBaseMapper().delete(getKeyWrapper(key)));
    }

    /**
     * 按业务键集合删除，最多 100 个键；空集合返回 false 且不执行 SQL。
     *
     * @param keys 业务键集合
     * @return 删除影响记录数大于零时为 true
     */
    public boolean deleteByKeys(Collection<Serializable> keys) {
        requireBusinessCrud();
        if (Objects.isNull(keys) || keys.isEmpty()) {
            return false;
        }
        if (keys.size() >= 100) {
            throw new IllegalArgumentException("批量删除的业务key不能大于100");
        }
        keys.forEach(AbstractMybatisAggregateRepository::requireBusinessKey);
        return SqlHelper.retBool(getBaseMapper().delete(getKeyWrapper(keys)));
    }

    /**
     * 按业务键查询聚合根。
     *
     * @param key 业务键
     * @return 匹配的聚合根
     */
    public M getByKey(String key) {
        requireBusinessCrud();
        if (Objects.isNull(key) || !StrKit.hasText(key)) {
            log.warn("The key annotated by @BizKey must not blank");
            return null;
        }
        P persistenceObject = getBaseMapper().selectOne(getKeyWrapper(key));
        return Objects.nonNull(persistenceObject) ? toModel(persistenceObject) : null;
    }

    /**
     * 按业务键批量查询聚合根。
     *
     * @param keys 业务键列表
     * @return 匹配的聚合根列表
     */
    public List<M> listByKey(List<Serializable> keys) {
        requireBusinessCrud();
        if (Objects.isNull(keys) || keys.isEmpty()) {
            return Collections.emptyList();
        }
        if (keys.size() >= 100) {
            throw new IllegalArgumentException("批量查询的业务key不能大于100");
        }
        return convert(getBaseMapper().selectList(getKeyWrapper(keys)));
    }

    /**
     * 为目标对象填充此适配器负责的数据。
     *
     * <p>MyBatis 实现调用 <code>modelClass.isInstance(model)</code>。</p>
     *
     * <p>单个聚合以只读列表交给批量填充扩展点；实现可以修改聚合字段。
     *
     * @param query 查询条件
     * @param model 待填充聚合根
     */
    @Override
    public void fill(Query<M> query, AggregateRoot<?> model) {
        if (modelClass.isInstance(model)) {
            fill(query, ImmutableList.of(modelClass.cast(model)));
        }
    }

    /**
     * Plus 的单条入口已委派给批量方法，先保留业务对单条方法的重写。
     *
     * @param query 当前操作的查询条件
     * @param model 需要补充关联数据的聚合
     */
    @Override
    public void fillOne(Query<M> query, M model) {
        fill(query, model);
    }

    /**
     * 将本次结果按设定的批大小交给关联处理器。
     *
     * @param query  查询条件
     * @param models 聚合根列表
     */
    @Override
    public void fill(Query<M> query, List<M> models) {
        if (Objects.isNull(batchFillHandler) || Objects.isNull(models) || models.isEmpty()) {
            return;
        }
        for (int start = 0; start < models.size(); start += fillBatchSize) {
            int end = Math.min(start + fillBatchSize, models.size());
            // 处理器失败必须向外传播，不能把部分填充结果当成完整成功。
            batchFillHandler.fill(query, new ArrayList<>(models.subList(start, end)));
        }
    }

    /**
     * 将持久化对象转换为领域模型。
     *
     * <p>MyBatis 实现调用 <code>BeanKit.copy(persistenceObject, modelClass)</code>。</p>
     *
     * @param persistenceObject persistence object
     * @return 由持久化数据构造的领域模型
     */
    @Override
    public M toModel(P persistenceObject) {
        if (Objects.isNull(persistenceObject)) {
            return null;
        }
        return BeanKit.copy(persistenceObject, modelClass);
    }

    /**
     * 将领域模型转换为仓储使用的持久化对象。
     *
     * <p>MyBatis 实现调用 <code>BeanKit.copy(model, persistenceObjectClass)</code>。</p>
     *
     * @param model domain model
     * @return 由领域模型生成的持久化对象
     */
    @Override
    public P toPersistenceObject(M model) {
        if (Objects.isNull(model)) {
            return null;
        }
        return BeanKit.copy(model, persistenceObjectClass);
    }

    /**
     * 将持久化对象列表转换为聚合根列表。
     *
     * @param persistenceObjects 持久化对象列表
     * @return 聚合根列表
     */
    protected List<M> convert(List<P> persistenceObjects) {
        if (Objects.isNull(persistenceObjects) || persistenceObjects.isEmpty()) {
            return new ArrayList<>();
        }
        return persistenceObjects.stream().map(this::toModel).collect(Collectors.toList());
    }

    /**
     * 构造默认查询条件。
     *
     * @param ignoreTenantId 是否忽略租户条件
     * @return 默认查询包装器
     */
    protected QueryWrapper<P> getDefaultWrapper(boolean ignoreTenantId) {
        QueryWrapper<P> wrapper = new QueryWrapper<>();
        TableInfo ti = tableInfo();
        if (!ignoreTenantId) {
            String tenantId = ThreadContext.get(ContextConstants.TENANT_ID);
            TableFieldInfo tenantField = findFieldInfoByAnnotation(ti, TenantId.class);
            if (Objects.nonNull(tenantField) && Objects.nonNull(tenantId)) {
                wrapper.eq(tenantField.getColumn(), tenantId);
            }
        }
        String systemId = ThreadContext.get(ContextConstants.SYSTEM_ID);
        TableFieldInfo systemField = findFieldInfoByAnnotation(ti, SystemId.class);
        if (Objects.nonNull(systemField) && Objects.nonNull(systemId)) {
            wrapper.eq(systemField.getColumn(), systemId);
        }
        return wrapper;
    }

    /**
     * 构造基础查询条件。
     *
     * @param query 查询条件
     * @return 基础查询包装器
     */
    protected QueryWrapper<P> getBaseWrapper(Query<M> query) {
        QueryWrapper<P> wrapper = getDefaultWrapper(query.isIgnoreTenantId());
        applyConditions(wrapper, query);
        applySelect(query, wrapper);
        applyGroupBy(query, wrapper);
        having(query, wrapper);
        applyOrderBy(query, wrapper);
        return wrapper;
    }

    /**
     * 将仓储可见性约束和业务条件合并到同一个查询中。
     *
     * @param query 业务查询对象
     * @return 已包含过滤条件的查询包装器
     */
    private QueryWrapper<P> filteredWrapper(Query<M> query) {
        query.requireEntityQuery();
        // 保留业务子类对可见行的限制，计数与写入无需读页的排序。
        QueryWrapper<P> wrapper = getBaseWrapper(query);
        wrapper.getExpression().getOrderBy().clear();
        return wrapper;
    }

    /**
     * 将 Query.getWhereConditions() 转换为 MyBatis-Plus QueryWrapper 条件。
     *
     * @param wrapper 接收生成条件的 MyBatis 查询封装器
     * @param query   用于生成筛选条件的聚合查询
     */
    private void applyConditions(QueryWrapper<P> wrapper, Query<M> query) {
        for (LambdaCondition condition : query.getWhereConditions()) {
            applyCondition(wrapper, condition);
        }
        val alternatives = query.getOrConditions();
        if (!alternatives.isEmpty()) {
            wrapper.and(group -> {
                for (int i = 0; i < alternatives.size(); i++) {
                    if (i > 0) {
                        group.or();
                    }
                    applyCondition(group, alternatives.get(i));
                }
            });
        }
    }

    /**
     * 将一个领域谓词转换为包装器上的条件。
     *
     * @param wrapper   接收查询条件的包装器
     * @param condition 待转换的领域查询条件
     */
    private void applyCondition(QueryWrapper<P> wrapper, LambdaCondition condition) {
        String column = translateProperty(condition);
        switch (condition.operator()) {
            case "=":
                wrapper.eq(column, condition.value());
                break;
            case "<>":
                wrapper.ne(column, condition.value());
                break;
            case ">":
                wrapper.gt(column, condition.value());
                break;
            case ">=":
                wrapper.ge(column, condition.value());
                break;
            case "<":
                wrapper.lt(column, condition.value());
                break;
            case "<=":
                wrapper.le(column, condition.value());
                break;
            case "LIKE":
                wrapper.like(column, condition.value());
                break;
            case "LIKE_LEFT":
                wrapper.likeLeft(column, condition.value());
                break;
            case "LIKE_RIGHT":
                wrapper.likeRight(column, condition.value());
                break;
            case "NOT_LIKE":
                wrapper.notLike(column, condition.value());
                break;
            case "IN":
                wrapper.in(column, (Collection<?>) condition.value());
                break;
            case "NOT_IN":
                wrapper.notIn(column, (Collection<?>) condition.value());
                break;
            case "IS_NULL":
                wrapper.isNull(column);
                break;
            case "IS_NOT_NULL":
                wrapper.isNotNull(column);
                break;
            default:
                throw new IllegalArgumentException("Unsupported query operator: " + condition.operator());
        }
    }

    /**
     * 将 Query.getOrderByConditions() 转换为 QueryWrapper 排序。
     *
     * @param query   用于生成筛选条件的聚合查询
     * @param wrapper 接收生成条件的 MyBatis 查询封装器
     */
    private void applyOrderBy(Query<M> query, QueryWrapper<P> wrapper) {
        val orders = QueryOrder.resolve(query, persistenceObjectClass, this::sortProperty);
        boolean orderedByKey = false;
        for (LambdaCondition orderBy : orders) {
            String column = translateProperty(orderBy);
            orderedByKey |= column.equalsIgnoreCase(tableInfo().getKeyColumn());
            wrapper.orderBy(true, "ASC".equals(orderBy.operator()), column);
        }
        if (!orders.isEmpty() && !orderedByKey && !query.hasSelect() && !query.hasGroupBy()
                && StrKit.hasText(tableInfo().getKeyColumn())) {
            wrapper.orderByAsc(tableInfo().getKeyColumn());
        }
    }

    /**
     * 根据持久化映射解析排序字段。
     *
     * @param name 调用方声明的排序字段
     * @return 与该排序项对应的属性名
     */
    private String sortProperty(String name) {
        val table = tableInfo();
        if (name.equals(table.getKeyProperty()) || name.equalsIgnoreCase(table.getKeyColumn())) {
            return table.getKeyProperty();
        }
        return table.getFieldList().stream()
                .filter(field -> name.equals(field.getProperty()) || name.equalsIgnoreCase(field.getColumn()))
                .map(TableFieldInfo::getProperty).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown default sort field: " + name));
    }

    /**
     * 构造业务键查询条件。
     *
     * @param key 业务键
     * @return 业务键查询包装器
     */
    protected QueryWrapper<P> getKeyWrapper(Serializable key) {
        TableInfo ti = tableInfo();
        TableFieldInfo bizKeyField = findFieldInfoByAnnotation(ti, BizKey.class);
        if (Objects.isNull(bizKeyField)) {
            throw new IllegalArgumentException("当前entity实体没找到业务key字段，请在entity实体中使用@BizKey注解标记对应的字段！");
        }
        QueryWrapper<P> wrapper = getDefaultWrapper(false);
        requireBusinessKeyTenant(ti);
        wrapper.eq(bizKeyField.getColumn(), key);
        return wrapper;
    }

    /**
     * 构造业务键查询条件。
     *
     * @param keys 业务键列表
     * @return 业务键查询包装器
     */
    protected QueryWrapper<P> getKeyWrapper(Collection<Serializable> keys) {
        TableInfo ti = tableInfo();
        TableFieldInfo bizKeyField = findFieldInfoByAnnotation(ti, BizKey.class);
        if (Objects.isNull(bizKeyField)) {
            throw new IllegalArgumentException("当前entity实体没找到业务key字段，请在entity实体中使用@BizKey注解标记对应的字段！");
        }
        QueryWrapper<P> wrapper = getDefaultWrapper(false);
        requireBusinessKeyTenant(ti);
        wrapper.in(bizKeyField.getColumn(), keys);
        return wrapper;
    }

    /**
     * 校验带租户字段的业务键操作已绑定当前租户。
     *
     * @param tableInfo 持久化对象的表元数据
     */
    private void requireBusinessKeyTenant(TableInfo tableInfo) {
        TableFieldInfo tenantField = findFieldInfoByAnnotation(tableInfo, TenantId.class);
        if (Objects.nonNull(tenantField) && Objects.isNull(ThreadContext.get(ContextConstants.TENANT_ID))) {
            throw new IllegalStateException("Business-key operations require a tenant context");
        }
    }

    /**
     * 在 TableInfo.fieldList 中查找标注了指定注解的字段。
     *
     * @param ti             对应持久化实体的 MyBatis 表元数据
     * @param annotationType 待匹配的字段注解类型
     * @return 匹配注解的字段元数据
     */
    private TableFieldInfo findFieldInfoByAnnotation(TableInfo ti, Class<? extends java.lang.annotation.Annotation> annotationType) {
        if (Objects.isNull(ti)) {
            return null;
        }
        for (TableFieldInfo tfi : ti.getFieldList()) {
            if (Objects.nonNull(tfi.getField()) && tfi.getField().isAnnotationPresent(annotationType)) {
                return tfi;
            }
        }
        return null;
    }

    /**
     * 在 TableInfo.fieldList 中查找指定 PO 字段（反射）。
     *
     * @param ti             对应持久化实体的 MyBatis 表元数据
     * @param annotationType 用于定位目标属性的注解类型
     * @return 匹配属性的字段元数据
     */
    private Field findFieldByProperty(TableInfo ti, Class<? extends java.lang.annotation.Annotation> annotationType) {
        if (Objects.isNull(ti)) {
            return null;
        }
        for (TableFieldInfo tfi : ti.getFieldList()) {
            if (Objects.nonNull(tfi.getField()) && tfi.getField().isAnnotationPresent(annotationType)) {
                return tfi.getField();
            }
        }
        return null;
    }

    /**
     * 把业务查询指定的投影列写入 MyBatis-Plus 包装器。
     *
     * @param query   业务查询及其筛选、投影或排序条件
     * @param wrapper 接收生成 SQL 条件和排序的 MyBatis-Plus 查询包装器
     */
    private void applySelect(Query<M> query, QueryWrapper<P> wrapper) {
        if (query.hasProjections()) {
            val columns = new ArrayList<String>();
            for (val item : query.getProjections()) {
                String field = Objects.isNull(item.property()) ? "*" : translateProperty(item.property());
                String expression;
                switch (item.kind()) {
                    case COLUMN:
                        expression = field;
                        break;
                    case COUNT:
                        expression = "COUNT(" + field + ")";
                        break;
                    case SUM:
                        expression = "SUM(" + field + ")";
                        break;
                    default:
                        throw new IllegalArgumentException("Unsupported projection: " + item.kind());
                }
                columns.add(expression + " AS p" + columns.size());
            }
            wrapper.select(columns.toArray(new String[0]));
        } else if (query.hasSelect()) {
            wrapper.select(query.getSelectColumns().stream().map(this::translateProperty).toArray(String[]::new));
        }
    }

    /**
     * 为包装器追加业务查询指定的分组列。
     *
     * @param query   业务查询及其筛选、投影或排序条件
     * @param wrapper 接收生成 SQL 条件和排序的 MyBatis-Plus 查询包装器
     */
    private void applyGroupBy(Query<M> query, QueryWrapper<P> wrapper) {
        if (query.hasGroupBy()) {
            for (Object obj : query.getGroupByColumns()) {
                String property = String.valueOf(obj);
                String column = translateProperty(property);
                wrapper.groupBy(column);
            }
        }
    }

    /**
     * 为已分组的查询追加聚合筛选条件。
     *
     * @param query   业务查询及其筛选、投影或排序条件
     * @param wrapper 接收生成 SQL 条件和排序的 MyBatis-Plus 查询包装器
     */
    private void having(Query<M> query, QueryWrapper<P> wrapper) {
        if (Objects.nonNull(query) && Objects.nonNull(query.getHaving()) && StrKit.hasText(query.getHaving())) {
            wrapper.having(query.getHaving());
        }
    }

    /**
     * 读取持久化对象的业务键。
     *
     * @param persistenceObject 持久化对象
     * @return 业务键值
     */
    protected String getKeyValue(P persistenceObject) {
        try {
            TableFieldInfo bizKeyField = findFieldInfoByAnnotation(tableInfo(), BizKey.class);
            if (Objects.isNull(bizKeyField) || Objects.isNull(bizKeyField.getField())) {
                return null;
            }
            Field keyField = bizKeyField.getField();
            keyField.setAccessible(true);
            Object value = keyField.get(persistenceObject);
            return Objects.nonNull(value) ? value.toString() : null;
        } catch (IllegalAccessException | IllegalArgumentException exception) {
            log.error("获取当前实体对象的key值出现错误！", exception);
            throw new IllegalArgumentException("获取当前实体对象的key值出现错误!");
        }
    }

    /**
     * 按主键重新读取写入结果并回填聚合。
     *
     * @param persistenceObject 数据库持久化对象
     * @param aggregate         需要持久化或回填的聚合对象
     */
    private void copyUpdatedPersistenceObject(P persistenceObject, AggregateRoot<?> aggregate) {
        TableInfo ti = tableInfo();
        if (Objects.isNull(ti.getKeyProperty())) {
            return;
        }
        Serializable id = (Serializable) ti.getPropertyValue(persistenceObject, ti.getKeyProperty());
        if (Objects.nonNull(id)) {
            P updated = getBaseMapper().selectById(id);
            if (Objects.nonNull(updated)) {
                BeanKit.copy(toModel(updated), aggregate);
            }
        }
    }

    /**
     * 在查询开启结果填充时对返回模型补齐扩展字段。
     *
     * @param query  业务查询及其筛选、投影或排序条件
     * @param models 本次写入或查询对应的领域模型列表
     */
    private void fillIfNecessary(Query<M> query, List<M> models) {
        if (Objects.nonNull(models) && !models.isEmpty() && query.shouldFill()) {
            fill(query, models);
        }
    }

    /**
     * 补齐插入前需要写入的时间和审计上下文字段。
     *
     * @param persistenceObject 数据库持久化对象
     */
    protected final void insertFill(P persistenceObject) {
        try {
            TableInfo ti = tableInfo();
            fillContextValue(findFieldByProperty(ti, TenantId.class), persistenceObject, ThreadContext.get(ContextConstants.TENANT_ID));
            fillContextValue(findFieldByProperty(ti, SystemId.class), persistenceObject, ThreadContext.get(ContextConstants.SYSTEM_ID));
            fillLogicDeleteValue(persistenceObject);
            // @OnCreate fields: 通过反射 PO 字段（保留原有 ddd4j 语义）
            for (Field field : FieldUtils.getAllFieldsList(persistenceObjectClass)) {
                if (field.isAnnotationPresent(OnCreate.class)) {
                    fillDateField(field, persistenceObject, false);
                }
            }
        } catch (IllegalAccessException ignored) {
            log.debug("Ignore insert fill failure: {}", ignored.getMessage());
        }
    }

    /**
     * 补齐更新前需要写入的时间和审计上下文字段。
     *
     * @param persistenceObject 数据库持久化对象
     */
    protected final void updateFill(P persistenceObject) {
        try {
            for (Field field : FieldUtils.getAllFieldsList(persistenceObjectClass)) {
                if (field.isAnnotationPresent(OnUpdate.class)) {
                    fillDateField(field, persistenceObject, true);
                }
            }
        } catch (IllegalAccessException ignored) {
            log.debug("Ignore update fill failure: {}", ignored.getMessage());
        }
    }

    /**
     * 在字段和值均存在时，转换并写入支持的上下文值。
     *
     * @param field             待处理的 Java 反射字段
     * @param persistenceObject 数据库持久化对象
     * @param value             当前条件操作数或待写入字段值
     * @throws IllegalAccessException 无法写入目标反射字段
     */
    private void fillContextValue(Field field, P persistenceObject, String value) throws IllegalAccessException {
        if (Objects.isNull(field) || Objects.isNull(value)) {
            return;
        }
        if (field.getType() == Long.class) {
            field.set(persistenceObject, Long.valueOf(value));
        } else if (field.getType() == Integer.class) {
            field.set(persistenceObject, Integer.valueOf(value));
        } else if (field.getType() == String.class) {
            field.set(persistenceObject, value);
        }
    }

    /**
     * 按 MyBatis-Plus 表元数据初始化逻辑删除标记。
     *
     * @param persistenceObject 数据库持久化对象
     * @throws IllegalAccessException 无法访问逻辑删除字段
     */
    private void fillLogicDeleteValue(P persistenceObject) throws IllegalAccessException {
        TableInfo ti = tableInfo();
        if (Objects.isNull(ti) || !ti.isWithLogicDelete()) {
            return;
        }
        TableFieldInfo logicField = ti.getLogicDeleteFieldInfo();
        if (Objects.isNull(logicField) || Objects.isNull(logicField.getField())) {
            return;
        }
        Field field = logicField.getField();
        TableLogic tableLogic = field.getAnnotation(TableLogic.class);
        if (Objects.isNull(tableLogic)) {
            return;
        }
        String defaultValue = tableLogic.value();
        if (Objects.isNull(defaultValue) || !StrKit.hasText(defaultValue)) {
            if (field.getType().equals(Boolean.class) || field.getType().equals(boolean.class)) {
                field.set(persistenceObject, false);
            } else if (field.getType().equals(Integer.class) || field.getType().equals(int.class)) {
                field.set(persistenceObject, 0);
            }
        } else if (field.getType().equals(Boolean.class) || field.getType().equals(boolean.class)) {
            field.set(persistenceObject, defaultValue.equals("0"));
        } else if (field.getType().equals(Integer.class) || field.getType().equals(int.class)) {
            field.set(persistenceObject, Integer.valueOf(defaultValue));
        }
    }

    /**
     * 插入时补齐缺省时间，更新时刷新已标注的字段。
     *
     * @param field             待处理的 Java 反射字段
     * @param persistenceObject 数据库持久化对象
     * @param refreshTime       是否覆盖已有时间
     * @throws IllegalAccessException 无法读写目标反射字段
     */
    private void fillDateField(Field field, P persistenceObject, boolean refreshTime) throws IllegalAccessException {
        if (!refreshTime && Objects.nonNull(FieldUtils.readField(field, persistenceObject, true))) {
            return;
        }
        if (field.getType().equals(LocalDateTime.class)) {
            FieldUtils.writeField(field, persistenceObject, LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS), true);
        } else if (field.getType().equals(LocalDate.class)) {
            FieldUtils.writeField(field, persistenceObject, LocalDate.now(), true);
        }
    }

}
