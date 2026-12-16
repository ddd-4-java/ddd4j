package io.ddd4j.sample.app.executor;

import com.google.common.collect.ImmutableSet;
import io.ddd4j.core.api.R;
import io.ddd4j.core.cqrs.command.Command;
import io.ddd4j.core.cqrs.command.CommandExecutor;
import io.ddd4j.sample.app.ReactiveCatalogService;
import io.ddd4j.sample.client.command.ChangeTradeOrderCmd;
import io.ddd4j.sample.client.command.ConfirmTradePaymentCmd;
import io.ddd4j.sample.client.command.CreateGoodsSpuCmd;
import io.ddd4j.sample.client.command.PlaceTradeOrderCmd;
import lombok.RequiredArgsConstructor;

import java.util.Set;

/**
 * 商品建档和下单的应用执行器，供各框架命令总线注册。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@RequiredArgsConstructor
public final class ReactiveCatalogCommands implements CommandExecutor<Command> {
    /**
     * 落实商品交易写用例的应用服务。
     */
    private final ReactiveCatalogService service;

    /**
     * 声明当前处理器可以接收的命令类型。
     *
     * @return 当前处理器声明可接收的命令类型集合
     */
    @Override
    public Set<Class<? extends Command>> supportedCommands() {
        return ImmutableSet.of(CreateGoodsSpuCmd.class, PlaceTradeOrderCmd.class, ConfirmTradePaymentCmd.class, ChangeTradeOrderCmd.class);
    }

    /**
     * 用当前处理器执行传入命令或操作。
     *
     * <p>此实现调用 <code>R.ok(service.create(create))</code>。</p>
     *
     * @param command 命令对象
     * @return 根据执行路径返回<code>R.ok(service.create(create))</code>、<code>R.ok(service.place(place))</code>、<code>R.ok(service.confirmPayment(payment))</code>
     */
    @Override
    public R<Object> execute(Command command) {
        if (command instanceof CreateGoodsSpuCmd) {
            CreateGoodsSpuCmd create = (CreateGoodsSpuCmd) command;
            return R.ok(service.create(create));
        }
        if (command instanceof PlaceTradeOrderCmd) {
            PlaceTradeOrderCmd place = (PlaceTradeOrderCmd) command;
            return R.ok(service.place(place));
        }
        if (command instanceof ConfirmTradePaymentCmd) {
            ConfirmTradePaymentCmd payment = (ConfirmTradePaymentCmd) command;
            return R.ok(service.confirmPayment(payment));
        }
        if (command instanceof ChangeTradeOrderCmd) {
            ChangeTradeOrderCmd change = (ChangeTradeOrderCmd) command;
            return R.ok(service.change(change));
        }
        throw new IllegalArgumentException("不支持的商品交易命令");
    }
}
