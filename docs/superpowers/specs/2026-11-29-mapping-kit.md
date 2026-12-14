# MappingKit 通用 Bean 映射

- `ddd4j-kit` 按业务标识注册和查询类型映射，提供单对象及列表转换。默认使用本模块的 `BeanKit.copy`。
- 转换按源对象的实际类型查询目标类型。列表以首元素的实际类型选择目标类型，保持输入顺序。空对象返回 null，null 或空列表返回可修改的空列表。
- 使用 `io.ddd4j.kit.lang.MappingKit` 作为唯一入口。原 Spring 包名的公开类已移除。使用旧入口的调用方需更换
  import，并在注册、查询及转换时传入相同的业务标识。调用列表转换时使用 `convertList`。
- 需要沿用 Spring Bean 拷贝规则的调用方可传入 `io.ddd4j.spring.util.BeanKit::copy`。默认拷贝会保留目标对象中对应源 null
  属性的值。
- 在 `ddd4j-kit` 验证命名空间隔离、单对象和列表转换、空输入及自定义拷贝函数。
