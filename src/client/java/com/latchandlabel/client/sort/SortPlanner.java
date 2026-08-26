package com.latchandlabel.client.sort;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure planner for group sorting. No Minecraft types, so it runs (and is fuzzed) without
 * bootstrapping the game.
 *
 * <p>Two stages. First a <b>target</b> is computed: every item is indexed, the variants are sorted,
 * and each variant is packed into chests in fill order, giving every chest an exact
 * {@code variant → item count}. Then a <b>realizer</b> produces the move script that transforms the
 * current contents into that target, ferrying items through the player inventory.
 *
 * <p>Realizing is passes of deposits and pulls. The fast realizer runs them at full buffer, which
 * opens each chest once per pass but gridlocks on a packed group: the buffer fills with surplus that
 * has nowhere to go, because every chest that wants it is itself full. The fallback realizer keeps
 * one inventory slot spare and spends it on a <b>swap</b> — evict a full chest's surplus into the
 * spare slot, then immediately deposit into the slot just freed. A full chest short of its target
 * always holds something it shouldn't, so a swap is always available and always ends with items
 * moving into place: two free inventory slots sort any group, given enough moves.
 *
 * <p>The plan either sorts completely, or reports {@code needsBuffer} before anything is touched.
 *
 * <p>Only items already in the group ever move (used slots are monotonic non-increasing) and the
 * player's own inventory is never involved.
 */
public final class SortPlanner {
    private static final int MAX_STEPS = 1_000_000; // anti-hang guard for degenerate input

    /** One item variant. {@code key} is identity; {@code sortKey} drives ordering. */
    public record Variant(String key, String sortKey, int maxStack) {
    }

    /**
     * One chest's sortable state. {@code capacitySlots} counts empty slots plus slots holding
     * sortable items (slots pinned by unsortable items are excluded); {@code contents} maps
     * variant key to item count.
     */
    public record ChestSnapshot(int capacitySlots, Map<String, Integer> contents) {
    }

    /** A pull ({@code pull=true}: chest → inventory) or deposit ({@code pull=false}: inventory → chest). */
    public record Move(String variantKey, int count, boolean pull) {
    }

    /**
     * One chest open. Executor: verify contents match {@code expectedContents}, run each move in
     * order (pulls out to the inventory, deposits in from it), and — when {@code arrange} — sort the
     * chest's slots. Only the last visit to a chest arranges, so it happens once, at its final state.
     */
    public record Visit(int chestIndex, List<Move> moves, boolean arrange, Map<String, Integer> expectedContents) {
    }

    /**
     * A returned plan always sorts the group completely. On a genuine buffer shortage {@code visits}
     * is empty, {@code complete} is false and {@code needsBuffer} is true — abort before moving.
     * {@code targetByChest} is each chest's final {@code variant → count}.
     */
    public record Plan(List<Visit> visits, Map<Integer, Map<String, Integer>> targetByChest,
                       boolean complete, boolean needsBuffer) {
    }

    private SortPlanner() {
    }

    /**
     * @param chests        per-chest snapshots in fill order (index 0 fills first)
     * @param variants      every variant appearing in {@code chests} or {@code inventoryExtra}
     * @param inventoryExtra in-flight items the bot ferried out of the group and must put back
     *                      (empty on a first run; the player's own inventory is never included)
     * @param freeInvSlots  empty player inventory slots the ferry may use as buffer
     */
    public static Plan plan(List<ChestSnapshot> chests, Map<String, Variant> variants,
                            Map<String, Integer> inventoryExtra, int freeInvSlots) {
        Map<String, Integer> totals = new HashMap<>(inventoryExtra);
        for (ChestSnapshot chest : chests) {
            chest.contents().forEach((k, v) -> totals.merge(k, v, Integer::sum));
        }
        Map<Integer, Map<String, Integer>> target = assignTargets(chests, variants, totals);

        List<String> depositOrder = new ArrayList<>(totals.keySet());
        depositOrder.sort(Comparator.<String, String>comparing(k -> variants.get(k).sortKey()).thenComparing(k -> k));
        // The ferried items already occupy inventory slots, and those slots come free as they are
        // deposited, so they count toward the buffer.
        int invCapSlots = freeInvSlots + slotsUsed(inventoryExtra, variants);

        // Prefer the fast realizer: full buffer, one open per chest per pass — the common case when
        // the group has slack. On a packed group it gridlocks; the swapping realizer then finishes
        // the job with more opens. Both are dry-runs, so discarding one never touches the world.
        Ops ops = realizeFast(chests, target, variants, inventoryExtra, invCapSlots, depositOrder);
        if (ops == null) {
            ops = realizeSwapping(chests, target, variants, inventoryExtra, invCapSlots, depositOrder);
        }
        if (ops == null) {
            return needsBuffer(target);
        }
        return new Plan(buildVisits(ops.moves(), ops.chests(), chests), target, true, false);
    }

    /** A move script under construction: parallel move + owning-chest lists. */
    private record Ops(List<Move> moves, List<Integer> chests) {
        Ops() {
            this(new ArrayList<>(), new ArrayList<>());
        }

        void add(int chest, Move move) {
            moves.add(move);
            chests.add(chest);
        }
    }

    /**
     * Fast realizer: pull every chest's surplus into the inventory (as much as fits), then deposit
     * every chest's deficits, repeatedly. One open per chest per pass. Returns null when a full
     * round moves nothing — the buffer filled with items whose destination chests are still full.
     */
    private static Ops realizeFast(List<ChestSnapshot> chests, Map<Integer, Map<String, Integer>> target,
                                   Map<String, Variant> variants, Map<String, Integer> inventoryExtra,
                                   int invCapSlots, List<String> depositOrder) {
        List<Map<String, Integer>> bag = freshBag(chests);
        Map<String, Integer> inv = new HashMap<>(inventoryExtra);
        Ops ops = new Ops();
        for (int steps = 0; steps <= MAX_STEPS; steps++) {
            boolean progress = pullPass(chests, target, variants, bag, inv, ops, invCapSlots);
            progress |= depositPass(chests, target, variants, bag, inv, ops, depositOrder);
            if (inv.isEmpty() && allSettled(bag, target)) {
                return ops;
            }
            if (!progress) {
                return null; // gridlocked — hand off to the swapping realizer
            }
        }
        return null;
    }

    /**
     * Swapping realizer: same passes, but ordinary pulls leave one inventory slot spare. When a pass
     * gets nowhere, that slot buys a swap (evict a full chest's surplus, deposit into the freed
     * slot), which always lands items on target — so with two free slots this only gives up when the
     * group itself has no legal arrangement left.
     */
    private static Ops realizeSwapping(List<ChestSnapshot> chests, Map<Integer, Map<String, Integer>> target,
                                       Map<String, Variant> variants, Map<String, Integer> inventoryExtra,
                                       int invCapSlots, List<String> depositOrder) {
        List<Map<String, Integer>> bag = freshBag(chests);
        Map<String, Integer> inv = new HashMap<>(inventoryExtra);
        Ops ops = new Ops();
        for (int steps = 0; steps <= MAX_STEPS; steps++) {
            boolean progress = depositPass(chests, target, variants, bag, inv, ops, depositOrder);
            progress |= pullPass(chests, target, variants, bag, inv, ops, invCapSlots - 1);
            if (inv.isEmpty() && allSettled(bag, target)) {
                return ops;
            }
            if (!progress && !swap(chests, target, variants, bag, inv, ops, invCapSlots, depositOrder)) {
                return null; // buffer too small
            }
        }
        return null;
    }

    /** Deposits, into every chest, whatever the inventory holds that the chest's target wants. */
    private static boolean depositPass(List<ChestSnapshot> chests, Map<Integer, Map<String, Integer>> target,
                                       Map<String, Variant> variants, List<Map<String, Integer>> bag,
                                       Map<String, Integer> inv, Ops ops, List<String> depositOrder) {
        boolean progress = false;
        for (int c = 0; c < chests.size(); c++) {
            Map<String, Integer> tgt = target.getOrDefault(c, Map.of());
            Map<String, Integer> cc = bag.get(c);
            int cap = chests.get(c).capacitySlots();
            for (String v : depositOrder) {
                int deficit = tgt.getOrDefault(v, 0) - cc.getOrDefault(v, 0);
                if (deficit <= 0) {
                    continue;
                }
                int take = Math.min(Math.min(deficit, inv.getOrDefault(v, 0)), roomFor(v, cc, cap, variants));
                if (take > 0) {
                    ops.add(c, new Move(v, take, false));
                    debit(inv, v, take);
                    cc.merge(v, take, Integer::sum);
                    progress = true;
                }
            }
        }
        return progress;
    }

    /** Pulls every chest's over-target items into the inventory, up to {@code invCapSlots} slots. */
    private static boolean pullPass(List<ChestSnapshot> chests, Map<Integer, Map<String, Integer>> target,
                                    Map<String, Variant> variants, List<Map<String, Integer>> bag,
                                    Map<String, Integer> inv, Ops ops, int invCapSlots) {
        boolean progress = false;
        for (int c = 0; c < chests.size(); c++) {
            Map<String, Integer> tgt = target.getOrDefault(c, Map.of());
            Map<String, Integer> cc = bag.get(c);
            for (Map.Entry<String, Integer> e : new ArrayList<>(cc.entrySet())) {
                int excess = e.getValue() - tgt.getOrDefault(e.getKey(), 0);
                if (excess <= 0) {
                    continue;
                }
                int take = Math.min(excess, roomFor(e.getKey(), inv, invCapSlots, variants));
                if (take > 0) {
                    ops.add(c, new Move(e.getKey(), take, true));
                    debit(cc, e.getKey(), take);
                    inv.merge(e.getKey(), take, Integer::sum);
                    progress = true;
                }
            }
        }
        return progress;
    }

    /**
     * Spends the spare slot: finds a chest that wants something the inventory holds but has no room
     * for it, evicts one of that chest's surplus variants into the spare slot, then deposits into
     * the slot just freed. Items always end up closer to target, so this can't loop forever. Only
     * commits an eviction that actually unblocks the deposit.
     */
    private static boolean swap(List<ChestSnapshot> chests, Map<Integer, Map<String, Integer>> target,
                                Map<String, Variant> variants, List<Map<String, Integer>> bag,
                                Map<String, Integer> inv, Ops ops, int invCapSlots, List<String> depositOrder) {
        for (String v : depositOrder) {
            int have = inv.getOrDefault(v, 0);
            if (have <= 0) {
                continue;
            }
            for (int c = 0; c < chests.size(); c++) {
                Map<String, Integer> tgt = target.getOrDefault(c, Map.of());
                Map<String, Integer> cc = bag.get(c);
                int cap = chests.get(c).capacitySlots();
                int deficit = tgt.getOrDefault(v, 0) - cc.getOrDefault(v, 0);
                if (deficit <= 0) {
                    continue;
                }
                for (Map.Entry<String, Integer> e : new ArrayList<>(cc.entrySet())) {
                    int excess = e.getValue() - tgt.getOrDefault(e.getKey(), 0);
                    if (excess <= 0) {
                        continue;
                    }
                    int evict = Math.min(excess, roomFor(e.getKey(), inv, invCapSlots, variants));
                    if (evict <= 0) {
                        continue;
                    }
                    Map<String, Integer> after = new HashMap<>(cc);
                    debit(after, e.getKey(), evict);
                    int give = Math.min(Math.min(deficit, have), roomFor(v, after, cap, variants));
                    if (give <= 0) {
                        continue; // frees no room for v — a different surplus (or chest) has to give
                    }
                    ops.add(c, new Move(e.getKey(), evict, true));
                    debit(cc, e.getKey(), evict);
                    inv.merge(e.getKey(), evict, Integer::sum);
                    ops.add(c, new Move(v, give, false));
                    debit(inv, v, give);
                    cc.merge(v, give, Integer::sum);
                    return true;
                }
            }
        }
        return false;
    }

    private static List<Map<String, Integer>> freshBag(List<ChestSnapshot> chests) {
        List<Map<String, Integer>> bag = new ArrayList<>();
        for (ChestSnapshot chest : chests) {
            bag.add(new HashMap<>(chest.contents()));
        }
        return bag;
    }

    private static boolean allSettled(List<Map<String, Integer>> bag, Map<Integer, Map<String, Integer>> target) {
        for (int c = 0; c < bag.size(); c++) {
            if (!isChestSettled(bag.get(c), target.getOrDefault(c, Map.of()))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isChestSettled(Map<String, Integer> cc, Map<String, Integer> tgt) {
        for (Map.Entry<String, Integer> e : cc.entrySet()) {
            if (e.getValue() > tgt.getOrDefault(e.getKey(), 0)) {
                return false;
            }
        }
        for (Map.Entry<String, Integer> e : tgt.entrySet()) {
            if (cc.getOrDefault(e.getKey(), 0) < e.getValue()) {
                return false;
            }
        }
        return true;
    }

    /** Coalesces the flat op list into per-chest visits, snapshotting each chest's contents at visit start. */
    private static List<Visit> buildVisits(List<Move> ops, List<Integer> opChest, List<ChestSnapshot> chests) {
        List<Map<String, Integer>> bag = new ArrayList<>();
        for (ChestSnapshot chest : chests) {
            bag.add(new HashMap<>(chest.contents()));
        }
        List<Visit> visits = new ArrayList<>();
        int i = 0;
        while (i < ops.size()) {
            int chest = opChest.get(i);
            Map<String, Integer> expected = new HashMap<>(bag.get(chest));
            List<Move> moves = new ArrayList<>();
            while (i < ops.size() && opChest.get(i) == chest) {
                Move m = ops.get(i);
                moves.add(m);
                if (m.pull()) {
                    debit(bag.get(chest), m.variantKey(), m.count());
                } else {
                    bag.get(chest).merge(m.variantKey(), m.count(), Integer::sum);
                }
                i++;
            }
            visits.add(new Visit(chest, moves, false, expected));
        }
        // Arrange each chest on its final visit (it's open and at its target counts there), so no
        // separate arrange pass is needed for chests the sort touched.
        Map<Integer, Integer> lastVisit = new HashMap<>();
        for (int v = 0; v < visits.size(); v++) {
            lastVisit.put(visits.get(v).chestIndex(), v);
        }
        for (int v : lastVisit.values()) {
            Visit old = visits.get(v);
            visits.set(v, new Visit(old.chestIndex(), old.moves(), true, old.expectedContents()));
        }
        return visits;
    }

    private static Plan needsBuffer(Map<Integer, Map<String, Integer>> target) {
        return new Plan(List.of(), target, false, true);
    }

    /** Packs each variant into chests in sort-key order, filling each chest to capacity. */
    static Map<Integer, Map<String, Integer>> assignTargets(List<ChestSnapshot> chests,
                                                            Map<String, Variant> variants,
                                                            Map<String, Integer> totals) {
        List<String> order = new ArrayList<>(totals.keySet());
        order.sort(Comparator.<String, String>comparing(k -> variants.get(k).sortKey()).thenComparing(k -> k));

        Map<Integer, Map<String, Integer>> target = new HashMap<>();
        int chestIndex = 0;
        int usedSlots = 0;
        for (String key : order) {
            int maxStack = variants.get(key).maxStack();
            int remaining = totals.get(key);
            while (remaining > 0 && chestIndex < chests.size()) {
                int capacity = chests.get(chestIndex).capacitySlots();
                if (usedSlots >= capacity) {
                    chestIndex++;
                    usedSlots = 0;
                    continue;
                }
                int freeSlots = capacity - usedSlots;
                int slotsForV = Math.min(ceilDiv(remaining, maxStack), freeSlots);
                int itemsForV = Math.min(remaining, slotsForV * maxStack);
                target.computeIfAbsent(chestIndex, k -> new HashMap<>()).merge(key, itemsForV, Integer::sum);
                usedSlots += ceilDiv(itemsForV, maxStack);
                remaining -= itemsForV;
            }
            if (chestIndex >= chests.size()) {
                break; // out of capacity; only reachable if items were added (never in a pure rearrange)
            }
        }
        return target;
    }

    /** Slots {@code contents} occupies, counting each variant as ceil(count / maxStack). */
    static int slotsUsed(Map<String, Integer> contents, Map<String, Variant> variants) {
        int slots = 0;
        for (Map.Entry<String, Integer> entry : contents.entrySet()) {
            slots += ceilDiv(entry.getValue(), variants.get(entry.getKey()).maxStack());
        }
        return slots;
    }

    /** How many more of {@code key} fit into {@code contents} bounded by {@code capacitySlots}. */
    private static int roomFor(String key, Map<String, Integer> contents, int capacitySlots,
                               Map<String, Variant> variants) {
        int maxStack = variants.get(key).maxStack();
        int have = contents.getOrDefault(key, 0);
        int roomInPartials = have == 0 ? 0 : ceilDiv(have, maxStack) * maxStack - have;
        int emptySlots = capacitySlots - slotsUsed(contents, variants);
        return roomInPartials + Math.max(0, emptySlots) * maxStack;
    }

    private static int ceilDiv(int a, int b) {
        return (a + b - 1) / b;
    }

    private static void debit(Map<String, Integer> map, String key, int amount) {
        if (amount <= 0) {
            return;
        }
        int next = map.getOrDefault(key, 0) - amount;
        if (next <= 0) {
            map.remove(key);
        } else {
            map.put(key, next);
        }
    }
}
