package io.ddd4j.guice.subject;

import com.google.inject.Binding;
import com.google.inject.Inject;
import com.google.inject.Injector;
import com.google.inject.Key;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.subject.SubjectProvider;

import java.util.Objects;

/**
 * Guice 实现的 Subject 提供者
 * <p>
 * 通过 Guice {@link Injector} 查找已绑定的 Subject 实现。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class GuiceSubjectProvider implements SubjectProvider {

    /**
     * Guice 注入器
     */
    @Inject
    private Injector injector;

    /**
     * 取得当前请求使用的认证主体接口。
     *
     * <p>优先使用请求认证时绑定的主体，其次查询显式 Guice 绑定。创建失败由容器报告。</p>
     *
     * @return 本次调用使用的认证主体接口
     */
    @Override
    public Subject getSubject() {
        Subject current = ThreadContext.getSubject();
        if (Objects.nonNull(current) || Objects.isNull(injector)) {
            return current;
        }
        Binding<Subject> binding = injector.getExistingBinding(Key.get(Subject.class));
        return Objects.isNull(binding) ? null : binding.getProvider().get();
    }
}
