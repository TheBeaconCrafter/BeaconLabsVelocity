package org.bcnlab.beaconLabsVelocity;

import com.google.inject.Inject;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyReloadEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.Player;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bcnlab.beaconLabsVelocity.command.JoinMeCommand;
import org.bcnlab.beaconLabsVelocity.command.LegalCommand;
import org.bcnlab.beaconLabsVelocity.command.ReportCommand;
import org.bcnlab.beaconLabsVelocity.command.ReportsCommand;
import org.bcnlab.beaconLabsVelocity.command.punishment.PunishmentCommandRegistrar;
import org.bcnlab.beaconLabsVelocity.config.PunishmentConfig;
import org.bcnlab.beaconLabsVelocity.config.AbuseConfig;
import org.bcnlab.beaconLabsVelocity.database.DatabaseManager;
import org.bcnlab.beaconLabsVelocity.listener.*;
import org.bcnlab.beaconLabsVelocity.command.chat.ChatReportCommand;

import java.util.UUID;
import org.bcnlab.beaconLabsVelocity.service.MaintenanceService;
import org.bcnlab.beaconLabsVelocity.service.MessageService;
import org.bcnlab.beaconLabsVelocity.service.PlayerStatsService;
import org.bcnlab.beaconLabsVelocity.service.PunishmentService;
import org.bcnlab.beaconLabsVelocity.service.LegalService;
import org.bcnlab.beaconLabsVelocity.service.ReportService;
import org.bcnlab.beaconLabsVelocity.service.ServerGuardService;
import org.bcnlab.beaconLabsVelocity.service.WhitelistService;
import org.bcnlab.beaconLabsVelocity.service.AntiBotService;
import org.bcnlab.beaconLabsVelocity.service.ScreeningService;
import org.bcnlab.beaconLabsVelocity.service.PlayerSettingsService;
import org.bcnlab.beaconLabsVelocity.service.FriendService;
import org.bcnlab.beaconLabsVelocity.command.admin.AntiAbuseCommand;
import org.bcnlab.beaconLabsVelocity.command.admin.IpInfoCommand;
import org.bcnlab.beaconLabsVelocity.brand.F3BrandService;
import org.bcnlab.beaconLabsVelocity.listener.VisualStateListener;
import org.bcnlab.beaconLabsVelocity.listener.ProtocolSyncListener;
import org.bcnlab.beaconLabsVelocity.listener.AntiBotListener;
import org.slf4j.Logger;
import org.spongepowered.configurate.ConfigurationNode;
import org.spongepowered.configurate.loader.ConfigurationLoader;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import org.bcnlab.beaconLabsVelocity.util.ColorParser;

@Plugin(id = "beaconlabsvelocity", name = "BeaconLabsVelocity", version = "1.9.0", url = "bcnlab.org", authors = {"Vincent Wackler"})
public class BeaconLabsVelocity {

    @Inject
    @DataDirectory
    private Path dataDirectory;

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private ConfigurationNode config;

    private String prefix;
    private String legacyPrefix;
    private final String version = "1.9.0";

    @Inject
    private Logger logger;

    @Inject
    private ProxyServer server;

    @Inject
    private CommandManager commandManager;    private PunishmentService punishmentService;
    private PunishmentConfig punishmentConfig;
    private DatabaseManager databaseManager;
    private PlayerStatsService playerStatsService;    private MaintenanceService maintenanceService;
    private MessageService messageService;
    private WhitelistService whitelistService;
    private ReportService reportService;
    private LegalService legalService;
    private ServerGuardService serverGuardService;
    private org.bcnlab.beaconLabsVelocity.service.RuntimeServerService runtimeServerService;
    private F3BrandService f3BrandService;
    private VisualStateListener visualStateListener;
    private org.bcnlab.beaconLabsVelocity.crossproxy.CrossProxyService crossProxyService;
    private FileChatLogger fileChatLogger;
    private AbuseConfig abuseConfig;
    private AntiBotService antiBotService;
    private ScreeningService screeningService;
    private PlayerSettingsService playerSettingsService;
    private FriendService friendService;
    private volatile boolean featherDebug = false;
    private final org.bcnlab.beaconLabsVelocity.util.DependencyTracker dependencyTracker = new org.bcnlab.beaconLabsVelocity.util.DependencyTracker();

    public org.bcnlab.beaconLabsVelocity.util.DependencyTracker getDependencyTracker() {
        return dependencyTracker;
    }

    @Inject
    public BeaconLabsVelocity(CommandManager commandManager) {
        // Commands are now registered in onProxyInitialization
    }

    @Subscribe
    public void onProxyInitialization(ProxyInitializeEvent event) {
        try {
            if (!Files.exists(dataDirectory)) {
                Files.createDirectories(dataDirectory);
            }
            java.io.File configFile = new java.io.File(dataDirectory.toFile(), "config.yml");
            if (!configFile.exists()) {
                java.nio.file.Files.copy(Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream("config.yml")), configFile.toPath());
            }
            ConfigurationLoader<?> loader = YamlConfigurationLoader.builder()
                    .path(configFile.toPath())
                    .build();
            config = loader.load();
            if (config != null) {
                prefix = config.node("prefix").getString("<gold>BeaconLabs</gold> <dark_gray>»</dark_gray> ");
                legacyPrefix = config.node("legacy-prefix").getString("&6BeaconLabs &8» &7");
            } else {
                logger.error("Failed to load config: Configuration is null");
                prefix = "&4ConfigError &8» ";
                legacyPrefix = "&4ConfigError &8» &7";
            }

        } catch (IOException e) {
            logger.error("Failed to load config!", e);
            prefix = "&4ConfigError &8» ";
            legacyPrefix = "&4ConfigError &8» &7";
        }

        // PacketEvents (bundled) - load early so it's ready for legal book GUI
        try {
            java.util.Optional<com.velocitypowered.api.plugin.PluginContainer> containerOpt = server.getPluginManager().fromInstance(this);
            if (containerOpt.isPresent()) {
                com.github.retrooper.packetevents.PacketEvents.setAPI(
                        io.github.retrooper.packetevents.velocity.factory.VelocityPacketEventsBuilder.build(
                                server, containerOpt.get(), logger, dataDirectory));
                // The bundled copy must not run its own GitHub update check: it is not a standalone plugin.
                com.github.retrooper.packetevents.PacketEvents.getAPI().getSettings().checkForUpdates(false);
                com.github.retrooper.packetevents.PacketEvents.getAPI().load();
                logger.info("PacketEvents (bundled) loaded.");
            }
        } catch (Throwable t) {
            logger.warn("PacketEvents could not be loaded: {}", t.getMessage());
        }

        // DatabaseManager
        databaseManager = new DatabaseManager(this, logger);
        databaseManager.connect();

        // Load punishment configuration and register commands/listeners
        try {
            punishmentConfig = new PunishmentConfig(dataDirectory, logger); // Assign to field
            // Initialize PunishmentService
            punishmentService = new PunishmentService(this, databaseManager, punishmentConfig, logger);
            // Register punishment commands
            new PunishmentCommandRegistrar(commandManager, punishmentConfig, punishmentService, this, server, logger).registerAll();
            // Register Listeners
            // Register the mute listener that handles all chat blocking for muted players
            server.getEventManager().register(this, new MuteListener(this, punishmentService, punishmentConfig, logger));
                  // Register the ban login listener to prevent banned players from joining
            server.getEventManager().register(this, new BanLoginListener(this, punishmentService, punishmentConfig, logger));
        } catch (IOException e) {
            logger.error("Failed to load punishments.yml or register punishment components", e);
        }
        
        // Abuse / AntiBot
        if (databaseManager != null && databaseManager.isConnected()) {
            abuseConfig = new AbuseConfig(dataDirectory.toFile(), logger);
            antiBotService = new AntiBotService(this, databaseManager, abuseConfig, logger, server);
            server.getEventManager().register(this, new AntiBotListener(antiBotService, logger));
            commandManager.register("aa", new AntiAbuseCommand(this, antiBotService, abuseConfig, server), "antiabuse");
            commandManager.register("ipinfo", new IpInfoCommand(this, antiBotService, server));
            commandManager.register("screen", new org.bcnlab.beaconLabsVelocity.command.admin.ScreenCommand(this));
            
            screeningService = new ScreeningService(this, abuseConfig, server);
            server.getEventManager().register(this, screeningService);
            
            logger.info("Abuse/AntiBot module initialized.");
        }
          // Initialize PlayerStatsService for playtime tracking and IP history
        if (databaseManager != null && databaseManager.isConnected()) {
            playerStatsService = new PlayerStatsService(this, databaseManager, logger);
            server.getEventManager().register(this, new PlayerStatsListener(this, playerStatsService, logger));
            logger.info("Player stats tracking has been enabled.");
        } else {
            logger.warn("Database is not connected. Player stats tracking will be disabled.");
        }
          // Initialize MaintenanceService
        maintenanceService = new MaintenanceService(this, server, logger);
        server.getEventManager().register(this, new MaintenanceListener(maintenanceService));
        logger.info("Maintenance service has been enabled.");

        // New services
        this.playerSettingsService = new PlayerSettingsService(this, databaseManager, logger);
        this.friendService = new FriendService(this, databaseManager, server, logger);

        // Initialize MessageService for private messaging
        messageService = new MessageService(this, server, logger);
        server.getEventManager().register(this, new MessageListener(this, messageService));
        logger.info("Message service has been enabled.");        // Initialize WhitelistService and register WhitelistListener if database is connected
        if (databaseManager != null && databaseManager.isConnected()) {
            whitelistService = new WhitelistService(this, server, databaseManager, logger);
            server.getEventManager().register(this, new WhitelistListener(this, whitelistService));
            logger.info("Whitelist service has been enabled.");
        } else {
            logger.warn("Database is not connected. Whitelist service will be disabled.");
        }
        
        // Initialize ReportService for player reporting system if database is connected
        if (databaseManager != null && databaseManager.isConnected()) {
            reportService = new ReportService(this, databaseManager, logger);
            
            // Register report commands
            commandManager.register("report", new ReportCommand(this, reportService));
            commandManager.register("reports", new ReportsCommand(this, reportService));
            
            logger.info("Report service has been enabled.");
        } else {
            logger.warn("Database is not connected. Report service will be disabled.");
        }
        
        // Legal (TOS/Privacy) - only when DB connected and legal enabled in config
        if (databaseManager != null && databaseManager.isConnected()) {
            legalService = new LegalService(this, databaseManager, logger);
            if (legalService.isEnabled()) {
                commandManager.register("legal", new LegalCommand(this, legalService));
                server.getEventManager().register(this, new LegalListener(this, legalService));
                if (com.github.retrooper.packetevents.PacketEvents.getAPI() != null) {
                    com.github.retrooper.packetevents.PacketEvents.getAPI().getEventManager().registerListener(
                            new org.bcnlab.beaconLabsVelocity.legal.LegalBookPacketListener(this, legalService));
                }
                logger.info("Legal (TOS/Privacy) feature has been enabled.");
            }
        }

        // Initialize ServerGuardService
        serverGuardService = new ServerGuardService(this, server, logger);
        runtimeServerService = new org.bcnlab.beaconLabsVelocity.service.RuntimeServerService(server,
                () -> config != null ? config.node("lobby-server").getString("lobby") : "lobby");
        server.getEventManager().register(this, new ServerGuardListener(this, serverGuardService));
        logger.info("Server guard system has been enabled.");

        // Cross-proxy (Redis)
        ConfigurationNode redisNode = config != null ? config.node("redis") : null;
        boolean redisEnabled = redisNode != null && redisNode.node("enabled").getBoolean(false);
        String proxyId = redisNode != null ? redisNode.node("proxy-id").getString("na") : "na";
        String sharedSecret = redisNode != null ? redisNode.node("shared-secret").getString("") : "";
        String publicHostname = redisNode != null ? redisNode.node("public-hostname").getString("") : "";
        boolean allowDoubleJoin = redisNode != null && redisNode.node("allow-double-join").getBoolean(false);
        crossProxyService = new org.bcnlab.beaconLabsVelocity.crossproxy.CrossProxyService(this, proxyId, sharedSecret, publicHostname, redisEnabled, allowDoubleJoin);
        if (redisEnabled) {
            crossProxyService.start(
                    redisNode.node("host").getString("localhost"),
                    redisNode.node("port").getInt(6379),
                    redisNode.node("password").getString(""),
                    redisNode.node("connect-timeout-ms").getInt(5000),
                    redisNode.node("reconnect-interval-ms").getInt(5000)
            );
            server.getEventManager().register(this, new CrossProxyLoginListener(this));
            server.getEventManager().register(this, new CrossProxyDisconnectListener(this));
            server.getEventManager().register(this, new CrossProxyServerSwitchListener(this));
        }
        
        f3BrandService = new F3BrandService(this, logger);
        server.getEventManager().register(this, new F3BrandListener(this, f3BrandService));
        if (f3BrandService.isEnabled()) {
            logger.info("Custom F3 brand is enabled.");
        }

        // Other Listeners
        server.getEventManager().register(this, new ChatFilterListener(this, server));
        server.getEventManager().register(this, new org.bcnlab.beaconLabsVelocity.listener.FriendNotificationListener(this));
        
        visualStateListener = new VisualStateListener(this);
        server.getEventManager().register(this, visualStateListener);
        server.getChannelRegistrar().register(ProtocolSyncListener.CHANNEL);
        server.getChannelRegistrar().register(ProtocolSyncListener.REQUEST_CHANNEL);
        server.getEventManager().register(this, new ProtocolSyncListener(this));
        
        // Plugin Message Channels
        server.getChannelRegistrar().register(com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier.from("beaconlabs:friend_dialog"));
        server.getChannelRegistrar().register(com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier.from("beaconlabs:settings_dialog"));
        
        server.getChannelRegistrar().register(org.bcnlab.beaconLabsVelocity.listener.SettingsUpdateListener.CHANNEL);
        server.getEventManager().register(this, new org.bcnlab.beaconLabsVelocity.listener.SettingsUpdateListener(this));
        
        server.getChannelRegistrar().register(org.bcnlab.beaconLabsVelocity.listener.FriendRequestListener.CHANNEL);
        server.getEventManager().register(this, new org.bcnlab.beaconLabsVelocity.listener.FriendRequestListener(this));

        server.getChannelRegistrar().register(org.bcnlab.beaconLabsVelocity.listener.ServerInfoListener.CHANNEL);
        server.getEventManager().register(this, new org.bcnlab.beaconLabsVelocity.listener.ServerInfoListener(this));
        
        server.getChannelRegistrar().register(org.bcnlab.beaconLabsVelocity.listener.ProxyCommandListener.CHANNEL);
        server.getEventManager().register(this, new org.bcnlab.beaconLabsVelocity.listener.ProxyCommandListener(this));
        
        server.getChannelRegistrar().register(com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier.from("beaconlabs:visual_state"));
        server.getChannelRegistrar().register(com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier.from("beaconlabs:info_dialog"));
        server.getChannelRegistrar().register(com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier.from("beaconlabs:report_dialog"));
        
        server.getEventManager().register(this, new org.bcnlab.beaconLabsVelocity.listener.ReportDialogListener(this));

        fileChatLogger = new FileChatLogger(getDataDirectory().toString());
        server.getEventManager().register(this, fileChatLogger);
        server.getEventManager().register(this, new PingListener(this, server));

        // Feather Server API integration (server list background + Discord Rich Presence)
        org.bcnlab.beaconLabsVelocity.feather.FeatherIntegration.init(this);

        // Register server commands
        new org.bcnlab.beaconLabsVelocity.command.server.ServerCommandRegistrar(
                commandManager, this, server, logger).registerAll();

        // Register core commands
        new org.bcnlab.beaconLabsVelocity.command.CoreCommandRegistrar(
                commandManager, this, server, logger).registerAll();

        // Register chat commands
        new org.bcnlab.beaconLabsVelocity.command.chat.ChatCommandRegistrar(
                commandManager, this, server, logger).registerAll();

        // Register utility commands
        new org.bcnlab.beaconLabsVelocity.command.util.UtilCommandRegistrar(
            commandManager, this, server, logger).registerAll();
        // Register admin commands
        new org.bcnlab.beaconLabsVelocity.command.admin.AdminCommandRegistrar(
            commandManager, punishmentConfig, punishmentService, this, server, logger).registerAll();        // Register JoinMeCommand 
        commandManager.register("joinme", new JoinMeCommand(this, server));

        // Register FriendCommand
        org.bcnlab.beaconLabsVelocity.command.social.FriendCommandRegistrar.registerAll(this, commandManager);
        
        // Register NicklistCommand
        commandManager.register(
            commandManager.metaBuilder("nicklist").build(),
            new org.bcnlab.beaconLabsVelocity.command.social.NicklistCommand(this)
        );
        org.bcnlab.beaconLabsVelocity.command.social.SettingsCommandRegistrar.registerAll(this, commandManager);

        // PacketEvents init (must be after load())
        try {
            if (com.github.retrooper.packetevents.PacketEvents.getAPI() != null) {
                com.github.retrooper.packetevents.PacketEvents.getAPI().init();
                logger.info("PacketEvents initialized.");
            }
        } catch (Throwable t) {
            logger.warn("PacketEvents init failed: {}", t.getMessage());
        }

        logger.info("BeaconLabsVelocity is initialized!");
    }

    @Subscribe
    public void onProxyReload(ProxyReloadEvent event) {
        Path configFile = dataDirectory.resolve("config.yml");
        try {
            ConfigurationLoader<?> loader = YamlConfigurationLoader.builder()
                    .path(configFile)
                    .build();
            config = loader.load();
            prefix = config != null
                    ? config.node("prefix").getString("<gold>BeaconLabs</gold> <dark_gray>»</dark_gray> ")
                    : "&4ConfigError &8» ";
            logger.info("BeaconLabsVelocity config.yml reloaded (includes f3-brand).");
        } catch (IOException e) {
            logger.warn("Failed to reload config.yml after proxy reload: {}", e.getMessage());
        }
    }

    @Subscribe
    public void onProxyShutdown(ProxyShutdownEvent event) {
        try {
            if (com.github.retrooper.packetevents.PacketEvents.getAPI() != null) {
                com.github.retrooper.packetevents.PacketEvents.getAPI().terminate();
            }
        } catch (Throwable ignored) {}
        // Drain queued playtime/session writes before closing the database pool.
        if (playerStatsService != null) {
            playerStatsService.shutdown();
        }
        if (crossProxyService != null) {
            crossProxyService.shutdown();
        }
        if (fileChatLogger != null) {
            fileChatLogger.shutdown();
        }
        if (databaseManager != null) {
            databaseManager.disconnect();
        }
        logger.info("BeaconLabsVelocity is shutting down.");
    }

    public Component getPrefix() {
        return MINI_MESSAGE.deserialize(prefix);
    }
    
    public Component getPrefix(com.velocitypowered.api.command.CommandSource source) {
        if (source instanceof com.velocitypowered.api.proxy.Player player) {
            try {
                int protocol = player.getProtocolVersion().getProtocol();
                if (server.getPluginManager().isLoaded("viaversion")) {
                    protocol = com.viaversion.viaversion.api.Via.getAPI().getPlayerVersion(player.getUniqueId());
                }
                if (protocol <= 47) { // 1.8.x
                    return net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacyAmpersand().deserialize(legacyPrefix);
                }
            } catch (Exception e) {}
        }
        return MINI_MESSAGE.deserialize(prefix);
    }

    public String getVersion() {
        return version;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public ConfigurationNode getConfig() {
        return config;
    }

    public ProxyServer getServer() {
        return server;
    }

    public Logger getLogger() {
        return logger;
    }    public Path getDataDirectory() {
        return dataDirectory;
    }
    
    /**
     * Saves the current configuration to file
     * @return true if saved successfully, false otherwise
     */
    public boolean saveConfig() {
        try {
            if (config == null) {
                logger.error("Cannot save config: Configuration is null");
                return false;
            }
            
            Path configPath = dataDirectory.resolve("config.yml");
            YamlConfigurationLoader loader = YamlConfigurationLoader.builder()
                .path(configPath)
                .build();
                
            loader.save(config);
            return true;
        } catch (IOException e) {
            logger.error("Failed to save config", e);
            return false;
        }
    }    public PlayerStatsService getPlayerStatsService() {
        return playerStatsService;
    }
    
    public MaintenanceService getMaintenanceService() {
        return maintenanceService;
    }
      public MessageService getMessageService() {
        return messageService;
    }
    
    public WhitelistService getWhitelistService() {
        return whitelistService;
    }

    public LegalService getLegalService() {
        return legalService;
    }

    public ServerGuardService getServerGuardService() {
        return serverGuardService;
    }

    public org.bcnlab.beaconLabsVelocity.service.RuntimeServerService getRuntimeServerService() {
        return runtimeServerService;
    }

    public PunishmentService getPunishmentService() {
        return punishmentService;
    }

    public org.bcnlab.beaconLabsVelocity.crossproxy.CrossProxyService getCrossProxyService() {
        return crossProxyService;
    }

    public F3BrandService getF3BrandService() {
        return f3BrandService;
    }

    public VisualStateListener getVisualStateListener() {
        return visualStateListener;
    }

    /** Show the golden duck (ente) title to a player. Used by /ente and cross-proxy ENTE. */
    public void showEnteTitleTo(Player player) {
        if (player == null) return;
        Component goldenDuck = Component.text("🦆")
                .color(NamedTextColor.GOLD)
                .decorate(TextDecoration.BOLD);
        Title title = Title.title(
                goldenDuck,
                Component.empty(),
                Title.Times.times(Duration.ZERO, Duration.ofSeconds(2), Duration.ofMillis(500))
        );
        player.showTitle(title);
    }

    public FileChatLogger getFileChatLogger() {
        return fileChatLogger;
    }

    /** When true, Feather join events (PlayerHelloEvent) are logged with player, platform, and enabled mods. */
    public boolean isFeatherDebug() {
        return featherDebug;
    }

    public void setFeatherDebug(boolean featherDebug) {
        this.featherDebug = featherDebug;
    }

    /**
     * Perform a chat report for a player on this proxy (read log, upload, publish result).
     * Used when another proxy requests a report via CHATREPORT_REQUEST.
     */
    public void performChatReportForPlayer(UUID targetUuid, String targetName, String reporterName) {
        if (fileChatLogger == null || crossProxyService == null || !crossProxyService.isEnabled()) return;
        try {
            String chatLog = fileChatLogger.readChatLog(targetUuid);
            String pasteLink = ChatReportCommand.uploadToPastebinWithFallback(chatLog);
            crossProxyService.publishChatReportResult(reporterName != null ? reporterName : "Unknown", targetName != null ? targetName : "Unknown", pasteLink);
        } catch (Exception e) {
            logger.warn("Failed to perform cross-proxy chat report for {}: {}", targetName, e.getMessage());
        }
    }
    
    public AntiBotService getAntiBotService() {
        return antiBotService;
    }
    
    public ScreeningService getScreeningService() {
        return screeningService;
    }
    
    public PlayerSettingsService getPlayerSettingsService() {
        return playerSettingsService;
    }
    
    public FriendService getFriendService() {
        return friendService;
    }
    
    public org.bcnlab.beaconLabsVelocity.config.AbuseConfig getAbuseConfig() {
        return abuseConfig;
    }
}
