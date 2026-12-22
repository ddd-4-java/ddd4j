package io.ddd4j.annotation.invocation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 将应用服务或指定公开方法交给宿主调用拦截器。仅标记边界，不改变领域对象的事务语义。
 * 代理调用才生效，同一对象内部调用不经过代理。
 *
 * @since 3.0.x
 */
@Documented
@Inherited
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface CatchAndLog {
}
