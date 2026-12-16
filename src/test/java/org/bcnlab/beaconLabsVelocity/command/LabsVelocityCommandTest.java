package org.bcnlab.beaconLabsVelocity.command;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import net.kyori.adventure.text.Component;
import org.bcnlab.beaconLabsVelocity.BeaconLabsVelocity;
import org.bcnlab.beaconLabsVelocity.service.RuntimeServerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class LabsVelocityCommandTest {

    private ProxyServer proxy;
    private RuntimeServerService service;
    private Logger logger;
    private BeaconLabsVelocity plugin;
    private LabsVelocityCommand command;

    @BeforeEach
    void setUp() {
        proxy = mock(ProxyServer.class);
        service = mock(RuntimeServerService.class);
        logger = mock(Logger.class);
        plugin = mock(BeaconLabsVelocity.class);
        command = new LabsVelocityCommand(plugin, proxy, service, logger);
    }

    private static SimpleCommand.Invocation invocation(CommandSource source, String... args) {
        SimpleCommand.Invocation inv = mock(SimpleCommand.Invocation.class);
        when(inv.source()).thenReturn(source);
        when(inv.arguments()).thenReturn(args);
        return inv;
    }

    private static ConsoleCommandSource console() {
        ConsoleCommandSource c = mock(ConsoleCommandSource.class);
        when(c.hasPermission(anyString())).thenReturn(true);
        return c;
    }

    @Test
    void consoleRegisterLogsExactlyOnceAndDoesNotEcho() {
        when(service.register("game1", "127.0.0.1:25599")).thenReturn(
                new RuntimeServerService.Result(true, List.of("BeaconLabs servers: registered game1 -> 127.0.0.1:25599")));
        ConsoleCommandSource console = console();
        command.execute(invocation(console, "servers", "register", "game1", "127.0.0.1:25599"));
        verify(logger, times(1)).info("BeaconLabs servers: registered game1 -> 127.0.0.1:25599");
        verify(console, never()).sendMessage(any(Component.class));
    }

    @Test
    void playerGetsMessageAndLogLine() {
        Player player = mock(Player.class);
        when(player.hasPermission(LabsVelocityCommand.SERVERS_PERMISSION)).thenReturn(true);
        when(service.unregister("game1")).thenReturn(
                new RuntimeServerService.Result(true, List.of("BeaconLabs servers: unregistered game1")));
        command.execute(invocation(player, "servers", "unregister", "game1"));
        verify(logger).info("BeaconLabs servers: unregistered game1");
        verify(player).sendMessage(any(Component.class));
    }

    @Test
    void playerWithoutPermissionIsRejected() {
        Player player = mock(Player.class);
        command.execute(invocation(player, "servers", "list"));
        verify(service, never()).list();
        verify(logger).warn("BeaconLabs servers: error missing permission beaconlabs.admin.servers");
        verify(player).sendMessage(any(Component.class));
    }

    @Test
    void wrongArityPrintsUsageError() {
        command.execute(invocation(console(), "servers", "register", "game1"));
        verify(service, never()).register(any(), any());
        verify(logger).warn("BeaconLabs servers: error usage: labsvelocity servers register <name> <host:port>");
    }

    @Test
    void unknownSubcommandPrintsUsageError() {
        command.execute(invocation(console(), "servers"));
        verify(logger).warn("BeaconLabs servers: error usage: labsvelocity servers <register|unregister|list>");
    }

    @Test
    void listWritesEveryLine() {
        when(service.list()).thenReturn(new RuntimeServerService.Result(true, List.of(
                "BeaconLabs servers: game1 -> 127.0.0.1:25599", "BeaconLabs servers: 1 runtime server(s)")));
        command.execute(invocation(console(), "servers", "list"));
        verify(logger).info("BeaconLabs servers: game1 -> 127.0.0.1:25599");
        verify(logger).info("BeaconLabs servers: 1 runtime server(s)");
    }

    @Test
    void noArgsStillShowsVersion() {
        when(plugin.getPrefix(any(CommandSource.class))).thenReturn(Component.empty());
        when(plugin.getVersion()).thenReturn("1.9.0");
        Player player = mock(Player.class);
        command.execute(invocation(player));
        verify(player).sendMessage(any(Component.class));
        verifyNoInteractions(service);
    }

    @Test
    void suggestions() {
        ConsoleCommandSource c = console();
        assertEquals(List.of("servers"), command.suggest(invocation(c)));
        assertEquals(List.of("servers"), command.suggest(invocation(c, "se")));
        assertEquals(List.of("register", "unregister", "list"), command.suggest(invocation(c, "servers", "")));
        assertEquals(List.of("unregister"), command.suggest(invocation(c, "servers", "un")));

        when(service.runtimeServerNames()).thenReturn(List.of("game1"));
        RegisteredServer lobby = mock(RegisteredServer.class);
        when(lobby.getServerInfo()).thenReturn(new ServerInfo("lobby", new InetSocketAddress("127.0.0.1", 1)));
        RegisteredServer game1 = mock(RegisteredServer.class);
        when(game1.getServerInfo()).thenReturn(new ServerInfo("game1", new InetSocketAddress("127.0.0.1", 2)));
        when(proxy.getAllServers()).thenReturn(List.of(lobby, game1));
        assertEquals(List.of("game1", "lobby"), command.suggest(invocation(c, "servers", "unregister", "")));
        assertEquals(List.of("lobby"), command.suggest(invocation(c, "servers", "unregister", "l")));
    }

    @Test
    void noSuggestionsWithoutPermission() {
        Player player = mock(Player.class);
        assertEquals(List.of(), command.suggest(invocation(player)));
        assertEquals(List.of(), command.suggest(invocation(player, "servers", "")));
    }
}
