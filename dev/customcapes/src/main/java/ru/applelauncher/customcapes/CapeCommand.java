package ru.applelauncher.customcapes;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.command.CommandSource;
import net.minecraft.command.Commands;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.util.text.StringTextComponent;

/**
 * /capes set <игрок> <id>  — выдать плащ (вызывает магазин из консоли)
 * /capes clear <игрок>     — снять плащ
 * Доступно только операторам и консоли (уровень 2).
 */
public final class CapeCommand {
    private CapeCommand() {}

    public static void register(CommandDispatcher<CommandSource> dispatcher) {
        dispatcher.register(Commands.literal("capes")
                .requires(src -> src.hasPermissionLevel(2))
                .then(Commands.literal("set")
                        .then(Commands.argument("player", net.minecraft.command.arguments.EntityArgument.player())
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(ctx -> {
                                            ServerPlayerEntity p = net.minecraft.command.arguments.EntityArgument
                                                    .getPlayer(ctx, "player");
                                            String id = StringArgumentType.getString(ctx, "id");
                                            CapeStore.set(p.getUniqueID(), id);
                                            CapeEvents.broadcastAll();
                                            ctx.getSource().sendFeedback(new StringTextComponent(
                                                    "Плащ " + id + " выдан игроку " + p.getName().getString()), true);
                                            return 1;
                                        }))))
                .then(Commands.literal("clear")
                        .then(Commands.argument("player", net.minecraft.command.arguments.EntityArgument.player())
                                .executes(ctx -> {
                                    ServerPlayerEntity p = net.minecraft.command.arguments.EntityArgument
                                            .getPlayer(ctx, "player");
                                    CapeStore.set(p.getUniqueID(), null);
                                    CapeEvents.broadcastAll();
                                    ctx.getSource().sendFeedback(new StringTextComponent(
                                            "Плащ снят у " + p.getName().getString()), true);
                                    return 1;
                                }))));
    }
}
