package org.bcnlab.beaconLabsVelocity.command;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bcnlab.beaconLabsVelocity.BeaconLabsVelocity;
import org.bcnlab.beaconLabsVelocity.service.RuntimeServerService;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class LabsVelocityCommand implements SimpleCommand {

    public static final String SERVERS_PERMISSION = "beaconlabs.admin.servers";
    private static final List<String> SERVERS_SUBCOMMANDS = List.of("register", "unregister", "list");

    private final BeaconLabsVelocity plugin;
    private final ProxyServer proxy;
    private final RuntimeServerService runtimeServers;
    private final Logger logger;

    public LabsVelocityCommand(BeaconLabsVelocity plugin) {
        this(plugin, plugin.getServer(), plugin.getRuntimeServerService(), plugin.getLogger());
    }

    public LabsVelocityCommand(BeaconLabsVelocity plugin, ProxyServer proxy,
                               RuntimeServerService runtimeServers, Logger logger) {
        this.plugin = plugin;
        this.proxy = proxy;
        this.runtimeServers = runtimeServers;
        this.logger = logger;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        String[] args = invocation.arguments();
        if (args.length > 0 && args[0].equalsIgnoreCase("servers")) {
            executeServers(source, args);
            return;
        }
        source.sendMessage(
                plugin.getPrefix(source)
                        .append(Component.text("BeaconLabsVelocity Version ", NamedTextColor.GRAY))
                        .append(Component.text(plugin.getVersion() + " ", NamedTextColor.GOLD))
                        .append(Component.text("by ItsBeacon", NamedTextColor.GRAY))
        );
    }

    private void executeServers(CommandSource source, String[] args) {
        RuntimeServerService.Result result;
        if (!source.hasPermission(SERVERS_PERMISSION)) {
            result = new RuntimeServerService.Result(false,
                    List.of(RuntimeServerService.OUTPUT_PREFIX + "error missing permission " + SERVERS_PERMISSION));
        } else if (runtimeServers == null) {
            result = new RuntimeServerService.Result(false,
                    List.of(RuntimeServerService.OUTPUT_PREFIX + "error runtime servers are not available"));
        } else {
            String sub = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
            result = switch (sub) {
                case "register" -> args.length == 4
                        ? runtimeServers.register(args[2], args[3])
                        : usage("labsvelocity servers register <name> <host:port>");
                case "unregister" -> args.length == 3
                        ? runtimeServers.unregister(args[2])
                        : usage("labsvelocity servers unregister <name>");
                case "list" -> args.length == 2
                        ? runtimeServers.list()
                        : usage("labsvelocity servers list");
                default -> usage("labsvelocity servers <register|unregister|list>");
            };
        }
        output(source, result);
    }

    private static RuntimeServerService.Result usage(String usage) {
        return new RuntimeServerService.Result(false,
                List.of(RuntimeServerService.OUTPUT_PREFIX + "error usage: " + usage));
    }

    /**
     * Writes each line once to the proxy log and, for non-console sources, to the source too.
     * The console source is the proxy log, so writing to both would duplicate the line there.
     */
    private void output(CommandSource source, RuntimeServerService.Result result) {
        for (String line : result.lines()) {
            if (result.success()) {
                logger.info(line);
            } else {
                logger.warn(line);
            }
            if (!(source instanceof ConsoleCommandSource)) {
                source.sendMessage(Component.text(line, result.success() ? NamedTextColor.GREEN : NamedTextColor.RED));
            }
        }
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        String[] args = invocation.arguments();
        boolean canServers = invocation.source().hasPermission(SERVERS_PERMISSION);
        if (args.length <= 1) {
            String prefix = args.length == 0 ? "" : args[0];
            return canServers && "servers".startsWith(prefix.toLowerCase(Locale.ROOT)) ? List.of("servers") : List.of();
        }
        if (!canServers || !args[0].equalsIgnoreCase("servers")) {
            return List.of();
        }
        if (args.length == 2) {
            return filter(SERVERS_SUBCOMMANDS, args[1]);
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("unregister")) {
            Set<String> names = new LinkedHashSet<>();
            if (runtimeServers != null) {
                names.addAll(runtimeServers.runtimeServerNames());
            }
            for (RegisteredServer s : proxy.getAllServers()) {
                names.add(s.getServerInfo().getName());
            }
            return filter(names, args[2]);
        }
        return List.of();
    }

    private static List<String> filter(Iterable<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String o : options) {
            if (o.toLowerCase(Locale.ROOT).startsWith(p)) {
                out.add(o);
            }
        }
        return out;
    }

    @Override
    public boolean hasPermission(Invocation invocation) {
        return true;
    }
}
