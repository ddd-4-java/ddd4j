package io.ddd4j.guice.i18n;

import io.ddd4j.core.constant.ContextConstants;
import io.ddd4j.core.context.ThreadContext;
import io.ddd4j.core.i18n.I18nProvider;
import io.ddd4j.core.i18n.ResourceBundleMessages;

import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Guice 实现的 i18n 提供者
 * <p>
 * 使用 Java 标准 {@link ResourceBundle} 加载 i18n 资源。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public class GuiceI18nProvider implements I18nProvider {

    /**
     * 使用请求语言读取资源并按同一语言格式化 printf 参数；后台调用使用 JVM 默认语言。
     *
     * @param key 消息 key
     * @param args 格式化参数
     * @return 本地化消息，资源缺失时原样返回消息键
     */
    @Override
    public String getMessage(String key, Object... args) {
        Locale locale = ThreadContext.get(ContextConstants.LOCALE, Locale.class).orElseGet(Locale::getDefault);
        return ResourceBundleMessages.find(key, locale, args).orElse(key);
    }
}
