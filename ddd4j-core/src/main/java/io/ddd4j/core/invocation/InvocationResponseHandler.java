package io.ddd4j.core.invocation;

/**
 * 应用服务的同步失败响应适配器。
 * @since 3.0.x
 */
@FunctionalInterface
public interface InvocationResponseHandler {
    /**
     * @param returnType 服务声明的返回类型
     * @param failure 已翻译并可公开的失败信息
     * @return 可赋给返回类型的对象，不支持时返回 null 并由宿主继续抛出原异常
     */
    Object handle(Class<?> returnType, InvocationFailure failure);
}
