package virtualscreens;

import arc.struct.IntSeq;
import arc.struct.IntSet;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.Vars;
import mindustry.graphics.BlockRenderer;

import java.lang.reflect.Array;
import java.lang.reflect.Field;

/**
 * Gives camera views their own visible-block lists.
 *
 * <p>{@link BlockRenderer#processBlocks()} keeps one set of lists for the last camera position. Without
 * this, every camera refresh throws away the main view's lists and the game has to rebuild them. While a
 * camera is drawn, the lists are replaced by a second set, and the main view's are put back afterwards.
 *
 * <p>The fields are private, so if a game update changes them this turns itself off and cameras fall back
 * to sharing the lists: slower, but still correct.
 */
final class BlockViewSwap {
    /** Lists rebuilt by processBlocks(). updateFloors is not one of them, see {@link #begin()}. */
    private static final String[] LISTS = {
            "tileview", "tileExtraCachedView", "tileWithConsumerView", "lightview",
            "procLinks", "procLights", "chunksToDraw", "chunksToDrawSet", "dirtyChunks",
            "queuedCacheDraws", "queuedCacheIndices"
    };
    private static final String[] POSITION = {"lastCamX", "lastCamY", "lastRangeX", "lastRangeY", "lastTeam"};

    private static Field[] listFields, positionFields;
    private static Field updateFloorsField, chunkSetField, dirtyField;
    private static boolean unavailable = false;

    /** Lists used by all cameras. They are rebuilt for every camera refresh. */
    private static Object[] cameraLists;
    private static Seq<?> noFloorUpdates;

    private static final Object[] mainLists = new Object[LISTS.length];
    private static final Object[] mainPosition = new Object[POSITION.length];
    private static Object mainFloorUpdates;
    private static boolean active = false;

    private BlockViewSwap() {
    }

    /** Switches the block renderer to the camera lists. Must be followed by {@link #end()}. */
    static void begin() {
        if (unavailable || active) return;
        BlockRenderer blocks = Vars.renderer.blocks;
        try {
            if (cameraLists == null) setup(blocks);

            for (int i = 0; i < LISTS.length; i++) mainLists[i] = listFields[i].get(blocks);
            for (int i = 0; i < POSITION.length; i++) mainPosition[i] = positionFields[i].get(blocks);
            mainFloorUpdates = updateFloorsField.get(blocks);
            active = true;

            for (int i = 0; i < LISTS.length; i++) listFields[i].set(blocks, cameraLists[i]);
            matchCacheCount(mainLists, cameraLists);
            // Floor updates belong to the game tick, so a camera must not run them a second time.
            updateFloorsField.set(blocks, noFloorUpdates);
            positionFields[0].setInt(blocks, -99);
        } catch (Throwable t) {
            unavailable = true;
            Log.warn("[VirtualScreener] Cannot separate camera block lists, using the slower path: @", t.toString());
            end();
        }
    }

    /** Puts the main view's lists back. */
    static void end() {
        if (!active) return;
        active = false;
        BlockRenderer blocks = Vars.renderer.blocks;
        try {
            for (int i = 0; i < LISTS.length; i++) listFields[i].set(blocks, mainLists[i]);
            for (int i = 0; i < POSITION.length; i++) positionFields[i].set(blocks, mainPosition[i]);
            updateFloorsField.set(blocks, mainFloorUpdates);

            // Drawing a camera can create sprite caches, and the main lists need a slot for each.
            matchCacheCount(cameraLists, mainLists);
            // Chunks still waiting to be redrawn may be visible in the main view as well.
            IntSet mainChunks = (IntSet) chunkSetField.get(blocks);
            IntSet mainDirty = (IntSet) dirtyField.get(blocks);
            ((IntSet) cameraLists[indexOf("dirtyChunks")]).each(chunk -> {
                if (mainChunks.contains(chunk)) mainDirty.add(chunk);
            });
        } catch (Throwable t) {
            unavailable = true;
            Log.err("[VirtualScreener] Could not restore the main view's block lists.", t);
        }
    }

    private static void setup(BlockRenderer blocks) throws ReflectiveOperationException {
        listFields = fields(LISTS);
        positionFields = fields(POSITION);
        updateFloorsField = field("updateFloors");
        chunkSetField = field("chunksToDrawSet");
        dirtyField = field("dirtyChunks");

        noFloorUpdates = emptyLike((Seq<?>) updateFloorsField.get(blocks));
        Object[] created = new Object[LISTS.length];
        for (int i = 0; i < LISTS.length; i++) created[i] = emptyCopy(listFields[i].get(blocks));
        cameraLists = created;
    }

    private static Object emptyCopy(Object value) {
        if (value instanceof Seq<?> seq) return emptyLike(seq);
        if (value instanceof IntSeq) return new IntSeq();
        if (value instanceof IntSet) return new IntSet();
        if (value instanceof Object[] array) {
            Object[] copy = (Object[]) Array.newInstance(array.getClass().getComponentType(), array.length);
            for (int i = 0; i < array.length; i++) copy[i] = emptyCopy(array[i]);
            return copy;
        }
        throw new IllegalStateException("unexpected list type " + value);
    }

    /** The game reads some backing arrays directly, so the element type has to stay the same. */
    private static Seq<?> emptyLike(Seq<?> seq) {
        return new Seq<>(seq.ordered, 64, seq.items.getClass().getComponentType());
    }

    /** Adds empty entries to {@code to} until it has one per sprite cache, like {@code from}. */
    @SuppressWarnings("unchecked")
    private static void matchCacheCount(Object[] from, Object[] to) {
        int index = indexOf("queuedCacheDraws");
        Seq<IntSeq>[] source = (Seq<IntSeq>[]) from[index], target = (Seq<IntSeq>[]) to[index];
        for (int layer = 0; layer < source.length; layer++) {
            while (target[layer].size < source[layer].size) target[layer].add(new IntSeq());
        }
    }

    private static int indexOf(String list) {
        for (int i = 0; i < LISTS.length; i++) {
            if (LISTS[i].equals(list)) return i;
        }
        throw new IllegalArgumentException(list);
    }

    private static Field[] fields(String[] names) throws NoSuchFieldException {
        Field[] result = new Field[names.length];
        for (int i = 0; i < names.length; i++) result[i] = field(names[i]);
        return result;
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = BlockRenderer.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
