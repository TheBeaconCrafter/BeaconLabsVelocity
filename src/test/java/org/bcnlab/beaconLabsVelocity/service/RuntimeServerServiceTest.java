package org.bcnlab.beaconLabsVelocity.service;

import com.velocitypowered.api.proxy.ConnectionRequestBuilder;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RuntimeServerServiceTest {

    /** Minimal in-memory stand-in for Velocity's server registry. */
    private final Map<String, RegisteredServer> registry = new HashMap<>();
    private final Map<String, List<Player>> playersByServer = new HashMap<>();
    private ProxyServer proxy;
    private String lobbyName = "lobby";
    private RuntimeServerService service;

    @BeforeEach
    void setUp() {
        proxy = mock(ProxyServer.class);
        when(proxy.getServer(any())).thenAnswer(inv -> Optional.ofNullable(registry.get(((String) inv.getArgument(0)).toLowerCase())));
        when(proxy.registerServer(any())).thenAnswer(inv -> {
            ServerInfo info = inv.getArgument(0);
            if (registry.containsKey(info.getName().toLowerCase())) {
                throw new IllegalArgumentException("already registered");
            }
            RegisteredServer rs = mockServer(info);
            registry.put(info.getName().toLowerCase(), rs);
            return rs;
        });
        doAnswer(inv -> {
            ServerInfo info = inv.getArgument(0);
            registry.remove(info.getName().toLowerCase());
            return null;
        }).when(proxy).unregisterServer(any());
        service = new RuntimeServerService(proxy, () -> lobbyName);
    }

    private RegisteredServer mockServer(ServerInfo info) {
        RegisteredServer rs = mock(RegisteredServer.class);
        when(rs.getServerInfo()).thenReturn(info);
        when(rs.getPlayersConnected()).thenAnswer(inv ->
                (Collection<Player>) playersByServer.getOrDefault(info.getName(), List.of()));
        return rs;
    }

    // ---- validation ----

    @ParameterizedTest
    @ValueSource(strings = {"survival", "Lobby_1", "a-b", "x", "0123456789012345678901234567890123456789012345678901234567890123"})
    void validNames(String name) {
        assertTrue(RuntimeServerService.isValidName(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "has space", "dot.name", "slash/x", "ümlaut",
            "01234567890123456789012345678901234567890123456789012345678901234"})
    void invalidNames(String name) {
        assertFalse(RuntimeServerService.isValidName(name));
    }

    @Test
    void nullNameIsInvalid() {
        assertFalse(RuntimeServerService.isValidName(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"127.0.0.1:25599", "localhost:1", "mc.example.org:65535", "my-host:25565",
            "[::1]:25565", "[2001:db8::1]:30000", "Example.ORG.:25565"})
    void validAddresses(String address) {
        assertTrue(RuntimeServerService.parseAddress(address).isPresent(), address);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "127.0.0.1", "127.0.0.1:0", "127.0.0.1:65536", "127.0.0.1:-1", "127.0.0.1:abc",
            ":25565", "host:", "256.1.1.1:25565", "1.2.3:25565", "::1:25565", "[::1]", "[::1]25565",
            "[nothex]:25565", "bad_host:25565", "-bad.host:25565", "host:255650", "a b:25565"})
    void invalidAddresses(String address) {
        assertTrue(RuntimeServerService.parseAddress(address).isEmpty(), address);
    }

    @Test
    void addressDisplayIsCanonical() {
        assertEquals("example.org:25565", RuntimeServerService.parseAddress("Example.ORG.:25565").orElseThrow().display());
        assertEquals("[::1]:25565", RuntimeServerService.parseAddress("[::1]:25565").orElseThrow().display());
    }

    @Test
    void ipLiteralsAreResolvedWithoutDnsAndHostnamesStayUnresolved() {
        InetSocketAddress ip = RuntimeServerService.parseAddress("127.0.0.1:25599").orElseThrow().toSocketAddress();
        assertFalse(ip.isUnresolved());
        InetSocketAddress host = RuntimeServerService.parseAddress("backend.invalid:25599").orElseThrow().toSocketAddress();
        assertTrue(host.isUnresolved());
        assertEquals("backend.invalid", host.getHostString());
    }

    // ---- register ----

    @Test
    void registerNewServer() {
        RuntimeServerService.Result r = service.register("game1", "127.0.0.1:25599");
        assertTrue(r.success());
        assertEquals(List.of("BeaconLabs servers: registered game1 -> 127.0.0.1:25599"), r.lines());
        verify(proxy).registerServer(any());
        assertEquals(25599, registry.get("game1").getServerInfo().getAddress().getPort());
    }

    @Test
    void registerSameAddressIsNoop() {
        service.register("game1", "127.0.0.1:25599");
        RuntimeServerService.Result r = service.register("game1", "127.0.0.1:25599");
        assertTrue(r.success());
        assertEquals(List.of("BeaconLabs servers: registered game1 -> 127.0.0.1:25599"), r.lines());
        verify(proxy, times(1)).registerServer(any());
        verify(proxy, never()).unregisterServer(any());
    }

    @Test
    void registerExistingConfigServerWithSameAddressIsNoopAndTracked() {
        registry.put("lobby", mockServer(new ServerInfo("lobby", new InetSocketAddress("127.0.0.1", 30066))));
        RuntimeServerService.Result r = service.register("lobby", "127.0.0.1:30066");
        assertTrue(r.success());
        verify(proxy, never()).registerServer(any());
        assertEquals(List.of("lobby"), service.runtimeServerNames());
    }

    @Test
    void registerDifferentAddressReplaces() {
        service.register("game1", "127.0.0.1:25599");
        RuntimeServerService.Result r = service.register("game1", "10.0.0.2:25600");
        assertTrue(r.success());
        assertEquals(List.of("BeaconLabs servers: registered game1 -> 10.0.0.2:25600"), r.lines());
        verify(proxy).unregisterServer(any());
        verify(proxy, times(2)).registerServer(any());
        InetSocketAddress addr = registry.get("game1").getServerInfo().getAddress();
        assertEquals("10.0.0.2", addr.getHostString());
        assertEquals(25600, addr.getPort());
    }

    @Test
    void registerRejectsInvalidInput() {
        RuntimeServerService.Result badName = service.register("bad name", "127.0.0.1:25599");
        assertFalse(badName.success());
        assertTrue(badName.lines().get(0).startsWith("BeaconLabs servers: error invalid server name"));

        RuntimeServerService.Result badAddr = service.register("game1", "127.0.0.1:70000");
        assertFalse(badAddr.success());
        assertTrue(badAddr.lines().get(0).startsWith("BeaconLabs servers: error invalid address"));
        verify(proxy, never()).registerServer(any());
    }

    @Test
    void registerReportsProxyFailure() {
        doThrow(new IllegalArgumentException("boom")).when(proxy).registerServer(any());
        RuntimeServerService.Result r = service.register("game1", "127.0.0.1:25599");
        assertFalse(r.success());
        assertEquals(List.of("BeaconLabs servers: error could not register game1: boom"), r.lines());
        assertTrue(service.runtimeServerNames().isEmpty());
    }

    // ---- unregister ----

    @Test
    void unregisterUnknownServerIsError() {
        RuntimeServerService.Result r = service.unregister("nope");
        assertFalse(r.success());
        assertEquals(List.of("BeaconLabs servers: error unknown server 'nope'"), r.lines());
        verify(proxy, never()).unregisterServer(any());
    }

    @Test
    void unregisterRemovesServer() {
        service.register("game1", "127.0.0.1:25599");
        RuntimeServerService.Result r = service.unregister("game1");
        assertTrue(r.success());
        assertEquals(List.of("BeaconLabs servers: unregistered game1"), r.lines());
        assertFalse(registry.containsKey("game1"));
        assertTrue(service.runtimeServerNames().isEmpty());
    }

    @Test
    void unregisterSendsPlayersToLobby() {
        registry.put("lobby", mockServer(new ServerInfo("lobby", new InetSocketAddress("127.0.0.1", 30066))));
        service.register("game1", "127.0.0.1:25599");
        Player player = mock(Player.class);
        ConnectionRequestBuilder request = mock(ConnectionRequestBuilder.class);
        when(player.createConnectionRequest(any())).thenReturn(request);
        playersByServer.put("game1", new ArrayList<>(List.of(player)));

        assertTrue(service.unregister("game1").success());
        verify(player).createConnectionRequest(registry.get("lobby"));
        verify(request).fireAndForget();
        verify(player, never()).disconnect(any(Component.class));
    }

    @Test
    void unregisterDisconnectsPlayersWithoutLobby() {
        lobbyName = "missing";
        service.register("game1", "127.0.0.1:25599");
        Player player = mock(Player.class);
        playersByServer.put("game1", List.of(player));

        assertTrue(service.unregister("game1").success());
        verify(player).disconnect(any(Component.class));
        verify(player, never()).createConnectionRequest(any());
    }

    @Test
    void unregisterLobbyItselfDisconnectsPlayers() {
        service.register("lobby", "127.0.0.1:30066");
        Player player = mock(Player.class);
        playersByServer.put("lobby", List.of(player));

        assertTrue(service.unregister("lobby").success());
        verify(player).disconnect(any(Component.class));
    }

    // ---- list ----

    @Test
    void listShowsRuntimeServersInOrder() {
        service.register("game1", "127.0.0.1:25599");
        service.register("game2", "mc.example.org:25600");
        assertEquals(List.of(
                "BeaconLabs servers: game1 -> 127.0.0.1:25599",
                "BeaconLabs servers: game2 -> mc.example.org:25600",
                "BeaconLabs servers: 2 runtime server(s)"), service.list().lines());
    }

    @Test
    void listEmpty() {
        assertEquals(List.of("BeaconLabs servers: 0 runtime server(s)"), service.list().lines());
    }

    @Test
    void listDropsServersRemovedElsewhere() {
        service.register("game1", "127.0.0.1:25599");
        registry.remove("game1");
        assertEquals(List.of("BeaconLabs servers: 0 runtime server(s)"), service.list().lines());
    }
}
