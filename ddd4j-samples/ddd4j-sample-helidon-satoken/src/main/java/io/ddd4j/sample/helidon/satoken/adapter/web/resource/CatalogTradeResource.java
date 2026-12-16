package io.ddd4j.sample.helidon.satoken.adapter.web.resource;

import io.ddd4j.core.subject.Subject;
import io.ddd4j.core.util.SubjectKit;
import io.ddd4j.sample.adapter.http.endpoint.CatalogEndpoints;
import io.ddd4j.sample.adapter.http.jaxrs.CatalogResource;

import javax.ws.rs.ForbiddenException;
import javax.ws.rs.NotAuthorizedException;
import javax.ws.rs.Path;

/**
 * Helidon 商品交易 HTTP 入口，转发商品和订单请求到共用的交易用例。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Path("/orders/catalog")
public class CatalogTradeResource extends CatalogResource {
    /**
     * 将传入的商品交易操作绑定到 HTTP 入口。
     *
     * @param catalog 已装配的商品交易 HTTP 操作
     */
    public CatalogTradeResource(CatalogEndpoints catalog) {
        super(catalog);
    }

    /**
     * 要求当前主体已登录并拥有请求操作所需的订单权限。
     *
     * @param method 操作类别，用于选择所需的订单权限
     * @throws NotAuthorizedException 当前主体未登录
     * @throws ForbiddenException     当前主体缺少所需订单权限
     */
    @Override
    protected void authorize(String method) {
        Subject subject = SubjectKit.getSubject();
        if (!subject.isAuthenticated()) {
            throw new NotAuthorizedException("Bearer");
        }
        String permission;
        switch (method) {
            case "GET":
                permission = "order:read";
                break;
            case "CANCEL":
                permission = "order:cancel";
                break;
            default:
                permission = "order:write";
                break;
        }
        if (!subject.isPermitted(permission)) {
            throw new ForbiddenException();
        }
    }

    /**
     * JAX-RS 资源退出时释放由该实例独占的实体管理器工厂。
     */
    @javax.annotation.PreDestroy
    public void releaseCatalog() {
        closeCatalog();
    }
}
