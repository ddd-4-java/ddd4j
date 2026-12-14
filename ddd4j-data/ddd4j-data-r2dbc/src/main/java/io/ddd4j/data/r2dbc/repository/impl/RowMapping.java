package io.ddd4j.data.r2dbc.repository.impl;

import java.util.Collections;
import com.google.common.collect.ImmutableList;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.ClassUtil;
import io.ddd4j.annotation.orm.OnCreate;
import io.ddd4j.annotation.orm.OnUpdate;
import io.ddd4j.annotation.orm.SystemId;
import io.ddd4j.annotation.orm.TenantId;
import io.ddd4j.core.cqrs.query.LambdaCondition;
import io.ddd4j.core.cqrs.query.PropertyRef;
import io.ddd4j.core.cqrs.query.PropertySpace;
import io.ddd4j.core.cqrs.query.Query;
import io.ddd4j.core.cqrs.query.QueryOrder;
import io.ddd4j.core.cqrs.query.QueryProjection;
import io.ddd4j.core.ddd.model.AggregateRoot;
import io.ddd4j.core.ddd.model.metadata.DomainFieldInfo;
import io.ddd4j.core.ddd.model.metadata.DomainModelHelper;
import io.ddd4j.core.ddd.model.metadata.DomainModelInfo;
import io.ddd4j.kit.lang.BeanKit;
import io.ddd4j.kit.lang.ReflectKit;
import io.ddd4j.kit.lang.StrKit;
import javax.persistence.Column;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.Table;
import javax.persistence.Transient;
import lombok.Value;
import lombok.experimental.Accessors;
import org.apache.commons.lang3.ClassUtils;
import org.apache.commons.lang3.EnumUtils;

import java.io.Serializable;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * 从仓储泛型和 PO 字段声明生成单表读写语句。由当前 R2DBC 连接绑定参数。
 *
 * @param <M>  聚合
 * @param <P>  持久化行
 * @param <ID> 主键
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
final class RowMapping<M extends AggregateRoot<ID>, P, ID extends Serializable> {
    /**
     * 单个 IN 查询的最大主键数。
     */
    public static final int QUERY_BATCH_SIZE = 256;

    /**
     * 领域聚合类型。
     */
    private final Class<M> modelType;
    /**
     * 业务表对应的数据对象类型。
     */
    private final Class<P> rowType;
    /**
     * 主键的 Java 类型。
     */
    private final Class<ID> idType;
    /**
     * 根据参数序号生成驱动占位符的函数。
     */
    private final IntFunction<String> marker;
    /**
     * 已校验的业务表名。
     */
    private final String table;
    /**
     * 用于按标识读写的主键列。
     */
    private final Property key;
    /**
     * 限定业务租户的列。
     */
    private final Property tenant;
    /**
     * 标识行是否已逻辑删除的列。
     */
    private final Property deleted;
    /**
     * 记录最后一次更新的审计列。
     */
    private final Property updatedTime;
    /**
     * 行映射包含的全部列。
     */
    private final List<Property> columns;
    /**
     * 按新增语句参数顺序排列的列。
     */
    private final List<Property> insert;
    /**
     * 按更新语句参数顺序排列的列。
     */
    private final List<Property> update;
    /**
     * 尚未追加查询条件的选列和表名子句。
     */
    private final String selectFrom;

    /**
     * 复用仓储已解析的类型，按行属性构造参数化 SQL。
     *
     * @param modelType 聚合类型
     * @param rowType   持久化行类型
     * @param idType    主键类型
     * @param marker    驱动的参数占位符
     */
    public RowMapping(Class<M> modelType, Class<P> rowType, Class<ID> idType, IntFunction<String> marker) {
        this.modelType = modelType;
        this.rowType = rowType;
        this.idType = idType;
        this.marker = Objects.requireNonNull(marker);
        Table naming = rowType.getAnnotation(Table.class);
        String convention = StrKit.toUnderlineCase(StrKit.removeSuffix(rowType.getSimpleName(), "PO"));
        String name = Objects.nonNull(naming) && StrKit.hasText(naming.name()) ? naming.name() : convention;
        table = Objects.nonNull(naming) && StrKit.hasText(naming.schema())
                ? identifier(naming.schema()) + "." + identifier(name) : identifier(name);
        List<DomainFieldInfo> declared = DomainModelHelper.getModelInfo(rowType, RowMapping.class, StrKit::toUnderlineCase)
                .getFieldList().stream().filter(info -> !info.getField().isAnnotationPresent(Transient.class)).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        boolean namedKey = declared.stream().anyMatch(info -> info.getField().isAnnotationPresent(Id.class));
        boolean explicitTenant = declared.stream().anyMatch(info -> info.getField().isAnnotationPresent(TenantId.class));
        boolean direct = rowType.equals(modelType);
        List<Property> mapped = new ArrayList<Property>();
        for (DomainFieldInfo info : declared) {
            mapped.add(Property.declared(info, namedKey, explicitTenant, direct));
        }
        key = mapped.stream().filter(c -> c.role == Role.ID).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Missing primary key on " + rowType.getName()));
        if (key.type != idType) {
            throw new IllegalArgumentException("Primary key type mismatch: " + key.field);
        }
        // 所有表均限制租户及逻辑删除。聚合直接作为行时，隐藏的审计列沿用订单表约定。
        tenant = complete(mapped, Role.TENANT_ID, String.class);
        deleted = complete(mapped, Role.DELETED, Byte.class);
        if (direct) {
            complete(mapped, Role.CREATED_BY, Long.class);
            complete(mapped, Role.CREATED_TIME, LocalDateTime.class);
            complete(mapped, Role.UPDATED_BY, Long.class);
            complete(mapped, Role.UPDATED_TIME, LocalDateTime.class);
        }
        if (!tenant.insertable() || (assignedIds() && !key.insertable())) {
            throw new IllegalArgumentException("The tenant and assigned primary key must be insertable on " + table);
        }
        updatedTime = mapped.stream().filter(c -> c.role == Role.UPDATED_TIME && c.updatable()).findFirst().orElse(null);
        HashSet<String> names = new HashSet<String>();
        HashSet<Role> roles = new HashSet<Role>();
        for (Property column : mapped) {
            if (!names.add(column.name.toLowerCase(Locale.ROOT))
                    || (column.role != Role.BUSINESS && !roles.add(column.role))) {
                throw new IllegalArgumentException("Duplicate persistence column or audit role: " + column.name);
            }
        }
        columns = ImmutableList.copyOf(mapped);
        insert = columns.stream().filter(Property::insertable).filter(c -> c != key || assignedIds()).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        update = columns.stream().filter(Property::updatable)
                .filter(c -> c.role == Role.BUSINESS || c.role == Role.UPDATED_BY || c.role == Role.UPDATED_TIME).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        selectFrom = "select " + names(columns) + " from " + table + " where ";
    }

    /**
     * 查找指定职责的列，缺少显式字段时补充约定映射。
     *
     * @param fields 按映射顺序排列的列定义
     * @param role   目标列在读写过程中的职责
     * @param type   待解析的 Java 类型
     * @return 承担该职责的列定义
     */
    private static Property complete(List<Property> fields, Role role, Class<?> type) {
        return fields.stream().filter(c -> c.role == role).findFirst().orElseGet(() -> {
            Property column = new Property(role.name().toLowerCase(Locale.ROOT), type, null, role, null);
            fields.add(column);
            return column;
        });
    }

    /**
     * 限制可直接写入 SQL 的表名和列名。
     *
     * @param name 待解析的名称
     * @return 通过标识符校验的名称
     */
    private static String identifier(String name) {
        if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("Invalid SQL identifier: " + name);
        }
        return name;
    }

    /**
     * 生成租户和逻辑删除限定条件。
     *
     * @param tenantIndex 租户参数的绑定位置
     * @return 仅允许访问当前租户未删除记录的 SQL 片段
     */
    private String visible(int tenantIndex) {
        return tenant.name + " = " + marker.apply(tenantIndex) + " and " + deleted.name + " = 0";
    }

    /**
     * 将主键条件与行可见性条件组合。
     *
     * @param index 从零开始的位置
     * @return 按主键读写时使用的谓词
     */
    private String byKey(int index) {
        return key.name + " = " + marker.apply(index) + " and " + visible(index + 1);
    }

    /**
     * 为连续参数生成方言对应的占位符。
     *
     * @param start 首个参数的位置
     * @param count 所需占位符数量
     * @return 按参数序号排列的占位符列表
     */
    private String markers(int start, int count) {
        return IntStream.range(start, start + count).mapToObj(marker).collect(Collectors.joining(", "));
    }

    /**
     * 按映射顺序拼接列名。
     *
     * @param values 按 SQL 列表顺序排列的列映射
     * @return 用于 SQL 列表的列名序列
     */
    private static String names(List<Property> values) {
        return values.stream().map(Property::name).collect(Collectors.joining(", "));
    }

    /**
     * 对同一租户、同一组条件生成查询和计数，供同步及响应式驱动执行。
     *
     * @param query    业务条件
     * @param tenantId 仓储绑定的租户
     * @return 用参数绑定的、仅包含可见行的查询
     */
    public RowSelection select(Query<M> query, String tenantId) {
        return new RowSelection(query, tenantId, selectFrom, "select count(*) from " + table + " where ",
                visible(0), key.name, this::queryColumn, marker, QueryOrder.resolve(query, rowType, name -> name));
    }

    /**
     * 只使用行映射中的真实列生成投影。别名留在结果映射中，默认实体排序和分页不参与汇总。
     *
     * @param query    业务筛选、投影与分组
     * @param tenantId 仓储绑定的租户
     * @return 两个驱动共用的投影语句与绑定参数
     */
    public RowSelection.Projection project(Query<M> query, String tenantId) {
        List<QueryProjection> projections = query.getProjections();
        if (projections.isEmpty() || StrKit.hasText(query.getHaving())) {
            throw new IllegalArgumentException("Expected a projection without raw HAVING");
        }
        StringJoiner columns = new StringJoiner(", ");
        List<String> aliases = new ArrayList<String>();
        for (QueryProjection projection : projections) {
            String name = Objects.isNull(projection.property()) ? "*" : domainColumn(projection.property());
            switch (projection.kind()) {
                case COLUMN:
                    columns.add(name);
                    break;
                case COUNT:
                    columns.add("count(" + name + ")");
                    break;
                case SUM:
                    columns.add("sum(" + name + ")");
                    break;
                default:
                    throw new IllegalArgumentException("Unsupported projection: " + projection.kind());
            }
            aliases.add(projection.alias());
        }
        List<Object> values = new ArrayList<>();
        String where = RowSelection.where(query, tenantId, visible(0), this::queryColumn, marker, values);
        String sql = "select " + columns + " from " + table + " where " + where;
        List<String> groups = query.getGroupByColumns().stream().map(this::domainColumn).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
        if (!groups.isEmpty()) {
            sql += " group by " + String.join(", ", groups);
        }
        if (query.hasOrderBy()) {
            StringJoiner order = new StringJoiner(", ");
            for (LambdaCondition condition : query.getOrderByConditions()) {
                String column = queryColumn(condition.propertyRef());
                if (!condition.isOrderBy()) {
                    throw new IllegalArgumentException("Invalid sort direction");
                }
                order.add(column + " " + condition.operator());
            }
            sql += " order by " + order;
        }
        return new RowSelection.Projection(sql, ImmutableList.copyOf(values), ImmutableList.copyOf(aliases));
    }

    /**
     * 将领域属性解析为持久化列。
     *
     * @param name 待解析的名称
     * @return 经映射校验的数据库列名
     */
    private String domainColumn(String name) {
        return queryColumn(new PropertyRef(PropertySpace.DOMAIN, modelType, name));
    }

    /**
     * 校验属性引用所属的类型并解析行映射。
     *
     * @param ref 领域或持久化属性引用
     * @return 引用属性映射的实际列名
     */
    private String queryColumn(PropertyRef ref) {
        ref.requireCompatible(modelType, rowType);
        String property = ref.property();
        if (ref.isDomain()) {
            DomainModelInfo<M> domain = DomainModelHelper.getModelInfo(modelType, RowSelection.class, Function.identity());
            String mapped = domain.getPoColumn(property);
            if (Objects.nonNull(mapped)) {
                property = mapped;
            }
        }
        for (Property column : columns) {
            if (column.name.equals(property) || (Objects.nonNull(column.field) && column.field.getName().equals(property))) {
                return column.name;
            }
        }
        throw new IllegalArgumentException("Unknown mapped property on " + rowType.getName() + ": " + property);
    }

    /**
     * 构造带可见性约束的行查询语句。
     *
     * @return 按主键和租户查询活动行的语句
     */
    public String selectSql() { return selectFrom + byKey(0); }

    /**
     * 构造当前租户可见的行列表查询。
     *
     * @return 按租户读取活动行的语句
     */
    public String listSql() { return selectFrom + visible(0) + " order by " + key.name; }

    /**
     * 按主键数量生成批量查询占位符。
     *
     * @param size 去重后的主键数量
     * @return 批量查询当前租户活动行的语句
     */
    public String selectByIdsSql(int size) {
        return selectFrom + visible(0) + " and " + key.name + " in (" + markers(1, size) + ")";
    }

    /**
     * 按可插入列的顺序生成新增语句。
     *
     * @return 插入一行的语句
     */
    public String insertSql() {
        return "insert into " + table + " (" + names(insert) + ") values (" + markers(0, insert.size()) + ")";
    }

    /**
     * 按可更新列的顺序生成更新语句。
     *
     * @return 更新显式主键对应活动行的语句
     */
    public String updateSql() {
        if (update.isEmpty()) {
            throw new IllegalStateException("No updatable column on " + table);
        }
        String assignments = IntStream.range(0, update.size()).mapToObj(i -> update.get(i).name + " = " + marker.apply(i))
                .collect(Collectors.joining(", "));
        return "update " + table + " set " + assignments + " where " + byKey(update.size());
    }

    /**
     * 从部分聚合中读取已提供的业务字段，与读操作共用租户、活动行和条件映射。
     *
     * @param changes    只携带本次修改值的聚合
     * @param query      业务条件
     * @param tenantId   当前租户
     * @param now        更新审计时间
     * @param parameters 按占位符顺序接收全部绑定值
     * @return 当前事务中执行的更新语句
     */
    public String patchSql(M changes, Query<M> query, String tenantId, LocalDateTime now, List<Object> parameters) {
        query.requireEntityQuery();
        if (!query.hasConditions() || query.hasSet()) {
            throw new IllegalArgumentException("A patch requires query predicates and supplies its own assignments");
        }
        StringJoiner assignments = new StringJoiner(", ");
        HashSet<String> assigned = new HashSet<String>();
        DomainModelInfo<M> fields = DomainModelHelper.getModelInfo(modelType, RowSelection.class, Function.identity());
        for (DomainFieldInfo field : fields.getFieldList()) {
            Field source = field.getField();
            Object value = ReflectKit.getFieldValue(changes, source);
            if (Objects.isNull(value) || (source.getType().isPrimitive()
                    && Objects.equals(value, ClassUtil.getPrimitiveDefaultValue(source.getType())))) {
                continue;
            }
            String mapped = field.getPoColumn();
            Property target = update.stream().filter(col -> col.role == Role.BUSINESS)
                    .filter(col -> col.name.equals(mapped) || col.field.getName().equals(mapped))
                    .findFirst().orElse(null);
            if (Objects.isNull(target) || target.field.isAnnotationPresent(SystemId.class)
                    || "system_id".equalsIgnoreCase(target.name)) {
                continue;
            }
            if (!assigned.add(target.name)) {
                throw new IllegalArgumentException("Multiple changes target the same column: " + target.name);
            }
            assignments.add(target.name + " = " + marker.apply(parameters.size()));
            parameters.add(value instanceof Enum<?> ? ((Enum<?>) value).name() : value);
        }
        if (assigned.isEmpty()) {
            throw new IllegalArgumentException("Conditional update requires a writable business field");
        }
        if (Objects.nonNull(updatedTime)) {
            assignments.add(updatedTime.name + " = " + marker.apply(parameters.size()));
            parameters.add(updatedTime.timestamp(now));
        }
        String where = RowSelection.where(query, tenantId, visible(parameters.size()), this::queryColumn, marker, parameters);
        return "update " + table + " set " + assignments + " where " + where;
    }

    /**
     * 生成带租户约束的逻辑删除语句。
     *
     * @return 逻辑删除当前租户活动行的语句
     */
    public String deleteSql() {
        if (!deleted.updatable()) {
            throw new IllegalStateException("Logical deletion requires an updatable column: " + deleted.name);
        }
        String set = deleted.name + " = 1";
        if (Objects.nonNull(updatedTime)) {
            set += ", " + updatedTime.name + " = " + marker.apply(0);
        }
        return "update " + table + " set " + set + " where " + byKey(Objects.isNull(updatedTime) ? 0 : 1);
    }

    /**
     * 依照新增语句的列顺序绑定数据和审计值。
     *
     * @param row      待插入行
     * @param tenantId 当前租户
     * @param now      本次写入时间
     * @param binder   驱动绑定函数
     */
    public void bindInsert(P row, String tenantId, LocalDateTime now, Binder binder) {
        if (assignedIds()) {
            Objects.requireNonNull(rowId(row), "Assigned primary key is required");
        }
        bind(insert, row, tenantId, now, false, binder);
    }

    /**
     * 绑定更新列以及主键和租户条件。
     *
     * @param id       显式主键
     * @param row      提供更新值的行
     * @param tenantId 当前租户
     * @param now      本次写入时间
     * @param binder   驱动绑定函数
     */
    public void bindUpdate(ID id, P row, String tenantId, LocalDateTime now, Binder binder) {
        bind(update, row, tenantId, now, true, binder);
        binder.bind(update.size(), id, idType);
        binder.bind(update.size() + 1, tenantId, String.class);
    }

    /**
     * 绑定逻辑删除所需的审计值与行定位条件。
     *
     * @param id       显式主键
     * @param tenantId 当前租户
     * @param now      本次写入时间
     * @param binder   驱动绑定函数
     */
    public void bindDelete(ID id, String tenantId, LocalDateTime now, Binder binder) {
        int index = 0;
        if (Objects.nonNull(updatedTime)) {
            binder.bind(index++, updatedTime.timestamp(now), updatedTime.type);
        }
        binder.bind(index++, id, idType);
        binder.bind(index, tenantId, String.class);
    }

    /**
     * 按列顺序绑定业务值、租户及审计字段。
     *
     * @param fields   按映射顺序排列的列定义
     * @param row      待映射的数据行
     * @param tenantId 当前业务租户标识
     * @param now      当前操作的时间基准
     * @param updating 是否按更新规则选择审计值
     * @param binder   负责绑定语句参数的回调
     */
    private void bind(List<Property> fields, P row, String tenantId, LocalDateTime now, boolean updating, Binder binder) {
        for (int i = 0; i < fields.size(); i++) {
            Property col = fields.get(i);
            Object value = col.get(row);
            switch (col.role) {
                case TENANT_ID:
                    value = tenantId;
                    break;
                case DELETED:
                    value = Convert.convert(col.type, 0);
                    break;
                case CREATED_TIME:
                    value = Objects.nonNull(value) ? value : col.timestamp(now);
                    break;
                case UPDATED_TIME: {
                    boolean fillOnCreate = Objects.isNull(value) && Objects.nonNull(col.field)
                            && col.field.isAnnotationPresent(OnCreate.class);
                    value = updating || fillOnCreate ? col.timestamp(now) : value;
                    break;
                }
                case CREATED_BY:
                case UPDATED_BY:
                    value = Objects.nonNull(value) ? value : Convert.convert(col.type, 0L);
                    break;
                default:
                    break;
            }
            binder.bind(i, value instanceof Enum<?> ? ((Enum<?>) value).name() : value, col.bindType());
        }
    }

    /**
     * 将驱动返回的行映射为持久化对象。
     *
     * @param reader 驱动提供的按列名和类型读取函数
     * @return 还原后的持久化行
     */
    public P read(BiFunction<String, Class<?>, Object> reader) {
        P row = ReflectKit.newInstance(rowType);
        for (Property col : columns) {
            if (Objects.nonNull(col.field)) {
                ReflectKit.setFieldValue(row, col.field, reader.apply(col.name, col.bindType()));
            }
        }
        return row;
    }

    /**
     * 按请求的主键顺序整理查询命中的记录。
     *
     * @param ids  调用方指定的主键顺序
     * @param rows 已查询到的活动行
     * @return 保持输入顺序的可见行
     */
    public List<P> inKeyOrder(List<ID> ids, List<P> rows) {
        HashMap<ID, P> byId = new HashMap<ID, P>();
        rows.forEach(row -> byId.put(rowId(row), row));
        return ids.stream().map(byId::get).filter(Objects::nonNull).collect(Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
    }

    /**
     * 将领域聚合转换为待写入的数据行。
     *
     * @param aggregate 新增或修改的聚合
     * @return 对应的持久化行
     */
    public P toRow(M aggregate) {
        return rowType.isInstance(aggregate) ? rowType.cast(aggregate) : BeanKit.copy(aggregate, rowType);
    }

    /**
     * 从持久化对象恢复领域聚合。
     *
     * @param row 持久化行
     * @return 对应的聚合
     */
    public M toModel(P row) {
        return modelType.isInstance(row) ? modelType.cast(row) : BeanKit.copy(row, modelType);
    }

    /**
     * 将写入后的行数据映射回聚合。
     *
     * @param aggregate 原聚合
     * @param row       本次写入后重新读取的行
     * @param mapper    独立 PO 的领域转换
     * @return 携带持久化结果的聚合
     */
    public M afterWrite(M aggregate, P row, Function<P, M> mapper) {
        if (!rowType.isInstance(aggregate) || !modelType.isInstance(row)) {
            return mapper.apply(row);
        }
        for (Property col : columns) {
            if (Objects.nonNull(col.field)) {
                ReflectKit.setFieldValue(aggregate, col.field, col.get(row));
            }
        }
        return aggregate;
    }

    /**
     * 从行对象读取仓储使用的主键。
     *
     * @param row 持久化行
     * @return 业务主键
     */
    public ID rowId(P row) { return idType.cast(key.get(row)); }

    /**
     * 判断新增前是否需要显式提供主键。
     *
     * @return 适配器是否应使用聚合已分配的主键
     */
    public boolean assignedIds() {
        return key.field.isAnnotationPresent(Id.class) && !key.field.isAnnotationPresent(GeneratedValue.class);
    }

    /**
     * 获取主键列名。
     *
     * @return 主键列名
     */
    public String idColumn() { return key.name; }

    /**
     * 驱动提供的位置参数绑定。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @FunctionalInterface
    public interface Binder {
        /**
         * 将当前列值按驱动要求绑定到语句。
         *
         * @param index 零起始参数位置
         * @param value 参数值，允许为空
         * @param type  驱动绑定的值类型
         */
        void bind(int index, Object value, Class<?> type);
    }

    /**
     * 标识持久化字段在主键、租户、审计和业务列中的用途。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    private enum Role {
        /**
         * 业务属性。
         */
        BUSINESS,
        /**
         * 主键。
         */
        ID,
        /**
         * 租户标识。
         */
        TENANT_ID,
        /**
         * 创建时间。
         */
        CREATED_TIME,
        /**
         * 更新时间。
         */
        UPDATED_TIME,
        /**
         * 创建者。
         */
        CREATED_BY,
        /**
         * 更新者。
         */
        UPDATED_BY,
        /**
         * 逻辑删除标记。
         */
        DELETED
    }

    /**
     * 记录单个持久化属性的反射字段、数据库列和读写规则。
     *
     * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
     * @since 2.0.x
     */
    @Value
    @Accessors(fluent = true)
    private static class Property {
        /**
         * 查询和写入使用的列名。
         */
        String name;
        /**
         * 列值对应的 Java 类型。
         */
        Class<?> type;
        /**
         * 持久化字段，按约定补充的列可以没有对应字段。
         */
        Field field;
        /**
         * 控制该列读写策略的职责。
         */
        Role role;
        /**
         * 字段上显式声明的列映射。
         */
        Column mapping;

        /**
         * 根据字段声明判断列名和写入职责。
         *
         * @param info           待映射的字段元数据
         * @param namedKey       是否显式指定了主键字段
         * @param explicitTenant 是否存在显式租户映射
         * @param direct         是否直接映射领域模型
         * @return 从字段元数据解析出的列定义
         */
        private static Property declared(DomainFieldInfo info, boolean namedKey, boolean explicitTenant, boolean direct) {
            Field field = info.getField();
            Column mapping = field.getAnnotation(Column.class);
            String name = Objects.nonNull(mapping) && StrKit.hasText(mapping.name()) ? mapping.name() : info.getPoColumn();
            GeneratedValue generation = field.getAnnotation(GeneratedValue.class);
            if (Objects.nonNull(generation) && (!field.isAnnotationPresent(Id.class)
                    || (generation.strategy() != GenerationType.AUTO && generation.strategy() != GenerationType.IDENTITY))) {
                throw new IllegalArgumentException("Expected @Id with AUTO or IDENTITY key generation on " + field);
            }
            Class<?> type = ClassUtils.primitiveToWrapper(field.getType());
            if (Modifier.isFinal(field.getModifiers()) || (direct && !ClassUtil.isSimpleValueType(type)
                    && type != UUID.class && type != byte[].class)) {
                throw new IllegalArgumentException("Use a mutable persistence row or @Transient for " + field);
            }
            Role role = role(field, name, namedKey, explicitTenant);
            if (role == Role.TENANT_ID && type != String.class) {
                throw new IllegalArgumentException("Tenant column must be a String on " + field);
            }
            return new Property(identifier(name), type, field, role, mapping);
        }

        /**
         * 根据主键、租户和审计约定识别字段职责。
         *
         * @param field          定义列映射的持久化字段
         * @param column         持久化列名
         * @param namedKey       是否显式指定了主键字段
         * @param explicitTenant 是否存在显式租户映射
         * @return 决定列读写方式的角色
         */
        private static Role role(Field field, String column, boolean namedKey, boolean explicitTenant) {
            if (field.isAnnotationPresent(Id.class)) {
                return Role.ID;
            }
            if (field.isAnnotationPresent(TenantId.class)) {
                return Role.TENANT_ID;
            }
            if (field.isAnnotationPresent(OnUpdate.class)) {
                return Role.UPDATED_TIME;
            }
            if (field.isAnnotationPresent(OnCreate.class)) {
                return Role.CREATED_TIME;
            }
            Role role = EnumUtils.getEnumIgnoreCase(Role.class, column);
            if (Objects.isNull(role)) {
                role = EnumUtils.getEnumIgnoreCase(Role.class, StrKit.toUnderlineCase(field.getName()), Role.BUSINESS);
            }
            if ((role == Role.ID && namedKey) || (role == Role.TENANT_ID && explicitTenant)) {
                return Role.BUSINESS;
            }
            return role;
        }

        /**
         * 判断构造新增语句时是否包含本列。
         *
         * @return 该列参与新增时为 {@code true}
         */
        boolean insertable() { return Objects.isNull(mapping) || mapping.insertable(); }

        /**
         * 判断构造更新语句时是否允许写入本列。
         *
         * @return 该列参与更新时为 {@code true}
         */
        boolean updatable() { return Objects.isNull(mapping) || mapping.updatable(); }

        /**
         * 确定驱动处理参数时使用的 Java 类型。
         *
         * @return 用于绑定列值的类型
         */
        Class<?> bindType() { return type.isEnum() ? String.class : type; }

        /**
         * 从持久化对象中读取当前字段。
         *
         * @param row 待映射的数据行
         * @return 字段值，未映射到实际字段时为空
         */
        Object get(Object row) { return Objects.isNull(field) ? null : ReflectKit.getFieldValue(row, field); }

        /**
         * 按审计字段的 Java 类型转换时间值。
         *
         * @param now 当前操作的时间基准
         * @return 与字段类型匹配的日期或时间
         */
        Object timestamp(LocalDateTime now) { return type == LocalDate.class ? now.toLocalDate() : now; }
    }
}
