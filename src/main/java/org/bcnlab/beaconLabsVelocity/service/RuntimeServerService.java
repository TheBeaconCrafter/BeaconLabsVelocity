package org.bcnlab.beaconLabsVelocity.service;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Registers and unregisters backend servers on the running proxy without a restart.
 * <p>
 * Registrations are kept only for the current proxy session (not persisted): the
 * caller (e.g. the Fugu panel) is expected to also write velocity.toml.
 */
public class RuntimeServerService {

    public static final String OUTPUT_PREFIX = "BeaconLabs servers: ";

    private static final Pattern NAME_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}");
    private static final Pattern HOSTNAME_PATTERN = Pattern.compile(
            "(?=.{1,253}$)([A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*\\.?");
    private static final Pattern IPV6_PATTERN = Pattern.compile("[0-9A-Fa-f:.]{2,45}");

    /** Result of a command: one or more output lines and whether it succeeded. */
    public record Result(boolean success, List<String> lines) {
        static Result ok(String... lines) {
            return new Result(true, List.of(lines));
        }

        static Result error(String reason) {
            return new Result(false, List.of(OUTPUT_PREFIX + "error " + reason));
        }
    }

    /** A parsed and validated {@code host:port}. */
    public record Address(String host, int port) {
        /** Canonical text form, with IPv6 literals in brackets. */
        public String display() {
            return (host.contains(":") ? "[" + host + "]" : host) + ":" + port;
        }

        boolean matches(InetSocketAddress other) {
            return other != null && other.getPort() == port && host.equalsIgnoreCase(stripBrackets(other.getHostString()));
        }

        InetSocketAddress toSocketAddress() {
            if (isIpLiteral(host)) {
                try {
                    // IP literals are parsed without a DNS lookup.
                    return new InetSocketAddress(InetAddress.getByName(host), port);
                } catch (UnknownHostException e) {
                    throw new IllegalArgumentException("invalid address " + host, e);
                }
            }
            // Hostnames stay unresolved; Velocity resolves them when connecting.
            return InetSocketAddress.createUnresolved(host, port);
        }
    }

    private final ProxyServer proxy;
    private final Supplier<String> lobbyServerName;
    /** Servers registered through this service in this proxy session, in registration order. */
    private final Map<String, Address> runtimeServers = new LinkedHashMap<>();

    public RuntimeServerService(ProxyServer proxy, Supplier<String> lobbyServerName) {
        this.proxy = proxy;
        this.lobbyServerName = lobbyServerName;
    }

    // ---- validation ----

    public static boolean isValidName(String name) {
        return name != null && NAME_PATTERN.matcher(name).matches();
    }

    /**
     * Parses {@code host:port} (IPv6 as {@code [addr]:port}).
     *
     * @return the address, or empty if it is not valid
     */
    public static Optional<Address> parseAddress(String input) {
        if (input == null || input.isEmpty() || input.length() > 300) {
            return Optional.empty();
        }
        String host;
        String portText;
        if (input.startsWith("[")) {
            int close = input.indexOf(']');
            if (close < 0 || close + 1 >= input.length() || input.charAt(close + 1) != ':') {
                return Optional.empty();
            }
            host = input.substring(1, close);
            portText = input.substring(close + 2);
            if (!host.contains(":") || !IPV6_PATTERN.matcher(host).matches() || !isIpLiteral(host)) {
                return Optional.empty();
            }
        } else {
            int colon = input.lastIndexOf(':');
            if (colon <= 0 || input.indexOf(':') != colon) {
                return Optional.empty();
            }
            host = input.substring(0, colon);
            portText = input.substring(colon + 1);
            boolean numericLike = host.chars().allMatch(c -> Character.isDigit(c) || c == '.');
            if (numericLike ? !IPV4_PATTERN.matcher(host).matches() : !HOSTNAME_PATTERN.matcher(host).matches()) {
                return Optional.empty();
            }
            if (host.endsWith(".")) {
                host = host.substring(0, host.length() - 1);
            }
        }
        if (portText.isEmpty() || portText.length() > 5 || !portText.chars().allMatch(Character::isDigit)) {
            return Optional.empty();
        }
        int port = Integer.parseInt(portText);
        if (port < 1 || port > 65535) {
            return Optional.empty();
        }
        return Optional.of(new Address(host.toLowerCase(Locale.ROOT), port));
    }

    static boolean isIpLiteral(String host) {
        if (IPV4_PATTERN.matcher(host).matches()) {
            return true;
        }
        if (host.contains(":") && IPV6_PATTERN.matcher(host).matches()) {
            try {
                InetAddress.getByName(host); // literal only: no DNS lookup for strings with ':'
                return true;
            } catch (UnknownHostException e) {
                return false;
            }
        }
        return false;
    }

    private static String stripBrackets(String host) {
        if (host != null && host.startsWith("[") && host.endsWith("]")) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    // ---- commands ----

    public synchronized Result register(String name, String addressText) {
        if (!isValidName(name)) {
            return Result.error("invalid server name '" + name + "' (use A-Z, a-z, 0-9, _ and -, max 64)");
        }
        Optional<Address> parsed = parseAddress(addressText);
        if (parsed.isEmpty()) {
            return Result.error("invalid address '" + addressText + "' (expected host:port, port 1-65535)");
        }
        Address address = parsed.get();
        String okLine = OUTPUT_PREFIX + "registered " + name + " -> " + address.display();

        InetSocketAddress socketAddress;
        try {
            socketAddress = address.toSocketAddress();
        } catch (IllegalArgumentException e) {
            return Result.error("invalid address '" + addressText + "'");
        }

        Optional<RegisteredServer> existing = proxy.getServer(name);
        if (existing.isPresent()) {
            ServerInfo info = existing.get().getServerInfo();
            if (address.matches(info.getAddress())) {
                runtimeServers.put(info.getName(), address);
                return Result.ok(okLine);
            }
            proxy.unregisterServer(info);
            runtimeServers.remove(info.getName());
        }
        try {
            proxy.registerServer(new ServerInfo(name, socketAddress));
        } catch (RuntimeException e) {
            return Result.error("could not register " + name + ": " + e.getMessage());
        }
        runtimeServers.put(name, address);
        return Result.ok(okLine);
    }

    public synchronized Result unregister(String name) {
        if (name == null || name.isEmpty()) {
            return Result.error("missing server name");
        }
        Optional<RegisteredServer> existing = proxy.getServer(name);
        if (existing.isEmpty()) {
            return Result.error("unknown server '" + name + "'");
        }
        RegisteredServer target = existing.get();
        ServerInfo info = target.getServerInfo();

        Collection<Player> players = target.getPlayersConnected();
        if (!players.isEmpty()) {
            String lobbyName = lobbyServerName.get();
            Optional<RegisteredServer> lobby = Optional.empty();
            if (lobbyName != null && !lobbyName.isBlank() && !lobbyName.equalsIgnoreCase(info.getName())) {
                lobby = proxy.getServer(lobbyName);
            }
            for (Player player : new ArrayList<>(players)) {
                if (lobby.isPresent()) {
                    player.createConnectionRequest(lobby.get()).fireAndForget();
                } else {
                    player.disconnect(Component.text(
                            "The server " + info.getName() + " was removed from the network.", NamedTextColor.RED));
                }
            }
        }

        try {
            proxy.unregisterServer(info);
        } catch (RuntimeException e) {
            return Result.error("could not unregister " + info.getName() + ": " + e.getMessage());
        }
        runtimeServers.remove(info.getName());
        return Result.ok(OUTPUT_PREFIX + "unregistered " + info.getName());
    }

    public synchronized Result list() {
        // Drop entries that were removed from the proxy by other means (e.g. another plugin).
        runtimeServers.keySet().removeIf(n -> proxy.getServer(n).isEmpty());
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, Address> e : runtimeServers.entrySet()) {
            lines.add(OUTPUT_PREFIX + e.getKey() + " -> " + e.getValue().display());
        }
        lines.add(OUTPUT_PREFIX + runtimeServers.size() + " runtime server(s)");
        return new Result(true, List.copyOf(lines));
    }

    /** Names of servers registered through this service, for tab completion. */
    public synchronized List<String> runtimeServerNames() {
        return new ArrayList<>(runtimeServers.keySet());
    }
}
