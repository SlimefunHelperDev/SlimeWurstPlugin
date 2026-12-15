package me.matl114.wurstintegration.modules;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import me.matl114.events.Event;
import me.matl114.events.Listener;
import me.matl114.events.impl.BlockUpdate;
import me.matl114.hacks.WorldTasks;
import me.matl114.hacks.utils.world.BlockPredicate;
import me.matl114.hacks.utils.world.BlockScanner;
import me.matl114.managers.config.Config;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;

public abstract class WurstWorldScannerModule extends WurstRenderModule {
    protected final Map<ChunkPos, Map<BlockPos, BlockState>> scannedBlocks = new ConcurrentHashMap<>();

    private boolean scannerInitialized;
    private boolean scannerRefreshPending;

    protected WurstWorldScannerModule(Config config, String moduleName, String path) {
        super(config, moduleName, path);
    }

    protected abstract boolean matchesScannedBlock(BlockPos pos, BlockState state);

    @Override
    public void registerAll() {
        super.registerAll();
        registerListener(Listener.getPreWorldScannListener(), this::requestWorldScan);
        registerListener(Listener.getResetWorldScannListener(), this::resetWorldScan);
        registerListener(Listener.getWorldAsyncScannChunk(), this::registerChunkScanner);
        registerListener(Listener.getWorldAsyncScannBlock(), this::onBlockScanResult);
        registerListener(Listener.getPostGameTick(), this::onScannerPostGameTick);
        scannerInitialized = true;
        if (enable.get()) {
            refreshWorldScanner();
        }
    }

    @Override
    public void onEnableModule() {
        super.onEnableModule();
        if (scannerInitialized) {
            refreshWorldScanner();
        }
    }

    @Override
    public void onDisableModule() {
        super.onDisableModule();
        if (scannerInitialized) {
            scannedBlocks.clear();
            refreshWorldScanner();
        }
    }

    protected final void refreshWorldScanner() {
        scannerRefreshPending = true;
        if (!checkNull()) {
            scannerRefreshPending = false;
            WorldTasks.restartWorldScanner();
        }
    }

    protected final void renderScanBoxes(WurstChunkArea area, int limit, int color) {
        if (checkNull()) {
            return;
        }
        ChunkPos center = mc.player.getChunkPos();
        int count = 0;
        for (var chunkEntry : scannedBlocks.entrySet()) {
            if (!area.contains(center, chunkEntry.getKey())) {
                continue;
            }
            for (BlockPos pos : chunkEntry.getValue().keySet()) {
                if (count++ >= limit) {
                    return;
                }
                boxCollector.submit(new Box(pos), color);
            }
        }
    }

    private void onScannerPostGameTick() {
        if (scannerRefreshPending && enable.get() && !checkNull()) {
            scannerRefreshPending = false;
            WorldTasks.restartWorldScanner();
        }
    }

    private void requestWorldScan(Event<Boolean> event) {
        if (enable.get()) {
            event.context(Boolean.TRUE);
        }
    }

    private void resetWorldScan() {
        scannedBlocks.clear();
    }

    private void registerChunkScanner(Event<List<BlockScanner>> event) {
        ChunkPos chunkPos = event.getArgs(0);
        scannedBlocks.remove(chunkPos);
        if (!enable.get()) {
            return;
        }

        BlockPredicate predicate = new BlockPredicate() {
            @Override
            public boolean isType(BlockState state) {
                return true;
            }

            @Override
            public boolean test(BlockPos pos, BlockState state) {
                return matchesScannedBlock(pos, state);
            }
        };
        event.context.add(new BlockScanner(predicate, (pos, state) -> {
            if (enable.get()) {
                scannedBlocks.computeIfAbsent(chunkPos, ignored -> new ConcurrentHashMap<>())
                        .put(pos.toImmutable(), state);
            }
        }));
    }

    private void onBlockScanResult(Event<BlockUpdate> event) {
        if (!enable.get()) {
            return;
        }
        BlockUpdate update = event.context;
        BlockPos pos = update.pos();
        ChunkPos chunkPos = new ChunkPos(pos);
        Map<BlockPos, BlockState> chunk = scannedBlocks.get(chunkPos);
        if (matchesScannedBlock(pos, update.newState())) {
            scannedBlocks.computeIfAbsent(chunkPos, ignored -> new ConcurrentHashMap<>())
                    .put(pos, update.newState());
        } else if (chunk != null) {
            chunk.remove(pos);
            if (chunk.isEmpty()) {
                scannedBlocks.remove(chunkPos, chunk);
            }
        }
    }
}
