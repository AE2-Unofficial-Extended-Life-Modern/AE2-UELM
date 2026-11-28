package appeng.me.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;

import appeng.api.config.Actionable;
import appeng.api.config.IncludeExclude;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IStackWatcher;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageWatcherNode;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.ChangeCountedStorage;
import appeng.me.storage.MEInventoryHandler;
import appeng.me.storage.NetworkStorage;
import appeng.util.BootstrapMinecraft;
import appeng.util.prioritylist.IPartitionList;

@BootstrapMinecraft
class StorageCacheConsistencyTest {
    private static final int SEEDS = 300;
    private static final int STEPS = 120;

    private final AEKey[] keys = {
            AEItemKey.of(Items.STONE), AEItemKey.of(Items.DIRT), AEItemKey.of(Items.DIAMOND),
            AEItemKey.of(Items.STICK), AEItemKey.of(Items.APPLE),
    };

    private enum LeafKind {
        EXACT,
        MARKED,
        COUNTED,
        SILENT
    }

    private enum Topology {
        TREE,
        PAIR,
        ANY
    }

    @Test
    void testSubnetworks() {
        runAll(Topology.TREE, false);
    }

    @Test
    void testSubnetworksWithReadsDuringChanges() {
        runAll(Topology.TREE, true);
    }

    @Test
    void testTwoNetworksMountingEachOther() {
        runAll(Topology.PAIR, false);
    }

    @Test
    void testTwoNetworksMountingEachOtherWithReadsDuringChanges() {
        runAll(Topology.PAIR, true);
    }

    @Test
    void testLoopsOfNetworks() {
        runAll(Topology.ANY, false);
    }

    @Test
    void testLoopsOfNetworksWithReadsDuringChanges() {
        runAll(Topology.ANY, true);
    }

    private void runAll(Topology topology, boolean reentrantReads) {
        for (var seed = 0; seed < SEEDS; seed++) {
            new Scenario(seed, reentrantReads, topology).run();
        }
    }

    private class Scenario {
        private final long seed;
        private final Random random;
        private final boolean reentrantReads;
        private final List<Net> nets = new ArrayList<>();
        private final List<String> log = new ArrayList<>();

        private final Topology topology;

        Scenario(long seed, boolean reentrantReads, Topology topology) {
            this.seed = seed;
            this.random = new Random(seed);
            this.reentrantReads = reentrantReads;
            this.topology = topology;
        }

        void run() {
            var netCount = topology == Topology.PAIR ? 2 : 2 + random.nextInt(3);
            for (var i = 0; i < netCount; i++) {
                nets.add(new Net(i));
            }
            for (var net : nets) {
                var leafCount = 1 + random.nextInt(2);
                for (var i = 0; i < leafCount; i++) {
                    var leaf = new Leaf(net, LeafKind.values()[random.nextInt(LeafKind.values().length)]);
                    for (var key : keys) {
                        if (random.nextInt(3) == 0) {
                            leaf.counter.add(key, 1 + random.nextInt(50));
                        }
                    }
                    net.leaves.add(leaf);
                    var priority = random.nextInt(3);
                    net.storage().mount(priority, leaf);
                    net.reference.mount(priority, leaf);
                    log.add("net" + net.id + " leaf " + leaf.kind + " " + toMap(leaf.counter));
                }
                if (random.nextBoolean()) {
                    net.addWatcher();
                    log.add("net" + net.id + " watched");
                }
            }
            for (var parent : nets) {
                for (var child : nets) {
                    if (topology == Topology.TREE && parent.id >= child.id
                            || topology == Topology.PAIR && parent == child) {
                        continue;
                    }
                    var chance = parent == child ? 12 : topology == Topology.ANY ? 3 : 2;
                    if (random.nextInt(chance) != 0) {
                        continue;
                    }
                    link(parent, child);
                }
            }

            tick();
            check("setup");
            for (var step = 0; step < STEPS; step++) {
                var ticked = step();
                if (ticked) {
                    checkWatchers("step " + step);
                }
                if (ticked || random.nextInt(3) == 0) {
                    check("step " + step);
                }
            }
            tick();
            checkWatchers("end");
            check("end");
        }

        private void link(Net parent, Net child) {
            var priority = random.nextInt(3);
            var kind = random.nextInt(4);
            if (kind == 0) {
                parent.storage().mount(priority, child.service.getCachedView());
                parent.reference.mount(priority, child.reference);
                log.add("net" + parent.id + " -> net" + child.id + " direct");
                return;
            }

            var allowExtraction = random.nextInt(4) != 0;
            var allowInsertion = random.nextInt(4) != 0;
            var filterOnExtract = random.nextBoolean();
            var filterAvailable = filterOnExtract && random.nextBoolean();
            var whitelist = random.nextBoolean();
            var filter = IPartitionList.builder();
            var filtered = new ArrayList<AEKey>();
            if (random.nextBoolean()) {
                for (var key : keys) {
                    if (random.nextBoolean()) {
                        filter.add(key);
                        filtered.add(key);
                    }
                }
            }
            var partitionList = filter.build();
            var bus = kind == 1;

            for (var reference : new boolean[] { false, true }) {
                MEStorage target = reference ? child.reference : child.service.getCachedView();
                var handler = bus ? new MEInventoryHandler(target) {
                } : new MEInventoryHandler(target);
                handler.setAllowExtraction(allowExtraction);
                handler.setAllowInsertion(allowInsertion);
                handler.setExtractFiltering(filterOnExtract, filterAvailable);
                handler.setWhitelist(whitelist ? IncludeExclude.WHITELIST : IncludeExclude.BLACKLIST);
                handler.setPartitionList(partitionList);
                (reference ? parent.reference : parent.storage()).mount(priority, handler);
            }
            log.add("net" + parent.id + " -> net" + child.id + (bus ? " bus" : " handler") + " extract="
                    + allowExtraction + " insert=" + allowInsertion + " filterOnExtract=" + filterOnExtract
                    + " filterAvailable=" + filterAvailable + " whitelist=" + whitelist + " " + filtered);
        }

        private void tick() {
            var order = new ArrayList<>(nets);
            Collections.shuffle(order, random);
            for (var ticked : order) {
                ticked.service.onServerEndTick();
            }
            log.add("tick " + order.stream().map(n -> "net" + n.id).toList());
        }

        private boolean step() {
            var net = nets.get(random.nextInt(nets.size()));
            var key = keys[random.nextInt(keys.length)];
            var amount = 1 + random.nextInt(40);
            switch (random.nextInt(6)) {
                case 0, 1 -> {
                    var inserted = net.service.getInventory().insert(key, amount, Actionable.MODULATE,
                            IActionSource.empty());
                    log.add("insert net" + net.id + " " + key + " x" + amount + " -> " + inserted);
                }
                case 2, 3 -> {
                    var extracted = net.service.getInventory().extract(key, amount, Actionable.MODULATE,
                            IActionSource.empty());
                    log.add("extract net" + net.id + " " + key + " x" + amount + " -> " + extracted);
                }
                case 4 -> {
                    var leaf = net.leaves.get(random.nextInt(net.leaves.size()));
                    if (leaf.kind != LeafKind.EXACT) {
                        leaf.counter.add(key, amount);
                        leaf.changes++;
                        if (leaf.kind == LeafKind.MARKED) {
                            net.service.markContentsChanged();
                        }
                        log.add("external net" + net.id + " " + leaf.kind + " " + key + " +" + amount);
                    }
                }
                default -> {
                    tick();
                    return true;
                }
            }
            return false;
        }

        private void checkWatchers(String when) {
            for (var net : nets) {
                if (net.watched != null) {
                    assertThat(net.watched)
                            .as("what watchers of net%s were told, seed %s, %s (reads during changes: %s)\n%s",
                                    net.id, seed, when, reentrantReads, String.join("\n", log))
                            .isEqualTo(toMap(net.reference.getAvailableStacks()));
                    assertThat(toMap(net.service.getCachedInventory()))
                            .as("cached inventory of net%s, seed %s, %s (reads during changes: %s)\n%s",
                                    net.id, seed, when, reentrantReads, String.join("\n", log))
                            .isEqualTo(toMap(net.reference.getAvailableStacks()));
                }
            }
        }

        private void check(String when) {
            var order = new ArrayList<>(nets);
            Collections.shuffle(order, random);
            for (var net : order) {
                var expected = toMap(net.reference.getAvailableStacks());
                var actual = toMap(net.service.getInventory().getAvailableStacks());
                assertThat(actual)
                        .as("seed %s, %s, net%s (reads during changes: %s)\n%s", seed, when, net.id,
                                reentrantReads, String.join("\n", log))
                        .isEqualTo(expected);
            }
        }

        private class Net {
            final int id;
            final StorageService service = new StorageService();
            final NetworkStorage reference = new NetworkStorage();
            final List<Leaf> leaves = new ArrayList<>();
            Map<AEKey, Long> watched;

            Net(int id) {
                this.id = id;
            }

            NetworkStorage storage() {
                return (NetworkStorage) service.getInventory();
            }

            void addWatcher() {
                watched = new HashMap<>();
                var watcher = new IStorageWatcherNode() {
                    @Override
                    public void updateWatcher(IStackWatcher newWatcher) {
                        newWatcher.setWatchAll(true);
                    }

                    @Override
                    public void onStackChange(AEKey what, long amount) {
                        if (amount == 0) {
                            watched.remove(what);
                        } else {
                            watched.put(what, amount);
                        }
                        if (reentrantReads) {
                            nets.get(random.nextInt(nets.size())).service.getCachedInventory();
                        }
                    }
                };
                // Not a Mockito mock: those are never freed while their stubs refer back to the network
                var node = (IGridNode) Proxy.newProxyInstance(IGridNode.class.getClassLoader(),
                        new Class<?>[] { IGridNode.class },
                        (proxy, method, args) -> method.getName().equals("getService")
                                && args[0] == IStorageWatcherNode.class ? watcher : null);
                service.addNode(node, null);
            }
        }

        private class Leaf implements ChangeCountedStorage {
            final Net owner;
            final LeafKind kind;
            final KeyCounter counter = new KeyCounter();
            long changes;

            @Override
            public long getChangeCount() {
                return kind == LeafKind.COUNTED ? changes : NOT_COUNTED;
            }

            Leaf(Net owner, LeafKind kind) {
                this.owner = owner;
                this.kind = kind;
            }

            @Override
            public boolean reportsExactChanges() {
                return kind == LeafKind.EXACT;
            }

            @Override
            public boolean reportsAllChanges() {
                return kind != LeafKind.SILENT;
            }

            @Override
            public long insert(AEKey what, long amount, Actionable mode, IActionSource source) {
                var accepted = Math.min(amount, 60);
                if (mode == Actionable.MODULATE) {
                    readSomeCache();
                    counter.add(what, accepted);
                }
                return accepted;
            }

            @Override
            public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
                var extracted = Math.min(amount, counter.get(what));
                if (extracted > 0 && mode == Actionable.MODULATE) {
                    readSomeCache();
                    counter.remove(what, extracted);
                }
                return extracted;
            }

            private void readSomeCache() {
                if (reentrantReads && random.nextBoolean()) {
                    nets.get(random.nextInt(nets.size())).service.getCachedInventory();
                }
            }

            @Override
            public void getAvailableStacks(KeyCounter out) {
                for (var entry : counter) {
                    if (entry.getLongValue() > 0) {
                        out.add(entry.getKey(), entry.getLongValue());
                    }
                }
            }

            @Override
            public Component getDescription() {
                return Component.literal("leaf of net" + owner.id);
            }
        }
    }

    private static Map<AEKey, Long> toMap(KeyCounter counter) {
        var result = new HashMap<AEKey, Long>();
        for (var entry : counter) {
            if (entry.getLongValue() != 0) {
                result.put(entry.getKey(), entry.getLongValue());
            }
        }
        return result;
    }
}
