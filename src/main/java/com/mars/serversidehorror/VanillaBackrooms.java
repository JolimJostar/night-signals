package com.mars.serversidehorror;

import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipFile;

/** Read just the placement data from Fawnoculus' Vanilla Backrooms 0.1.2.
 * The dependency is never added to the class path or Fabric's mods directory.
 * Decode once at world startup. Worldgen workers only access immutable plans.
 */
final class VanillaBackrooms {
    static final String FILE = "Vanilla-Backrooms-0.1.2+1.21.11.jar";
    private static final String SHA = "891ffbe9ec1550e0a653331dd0f019b307671a95fdf5ef16fdaa5d1f98e199a4";
    private static final String DATA = "data/vanilla_backrooms/";
    private static final String POOLS = DATA + "worldgen/template_pool/";
    private static final String PREFIX = "vanilla_backrooms:";
    static final int SIDE = 48;
    private static final Set<String> OMITTED = Set.of("level_0/common/7", "level_0/common/11", "level_0/common/20");
    private final Map<String, List<Template>> common = new HashMap<>();
    private final Map<String, List<Template>> pools = new HashMap<>();
    private static final Rotation[] ROTATIONS = Rotation.values();

    static VanillaBackrooms load() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE);
        try {
            if (!Files.isRegularFile(path) || Files.size(path) > 2_000_000 ||
                    !HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))).equals(SHA))
                throw new IOException("Missing or different Vanilla Backrooms 0.1.2 at " + path);
            try (var zip = new ZipFile(path.toFile())) {
                return new VanillaBackrooms(zip);
            }
        } catch (Exception e) {
            Constants.LOG.warn("Backrooms entry disabled. Check config/{} (original unmodified mod).", FILE, e);
            return null;
        }
    }

    private VanillaBackrooms(ZipFile zip) throws IOException {
        var templates = new HashMap<String, Template>();
        for (var entry : Collections.list(zip.entries())) {
            String name = entry.getName();
            if (!name.startsWith(POOLS + "level_") || !name.endsWith(".json")) continue;
            var choices = new ArrayList<Template>();
            try (var reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
                for (var raw : JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("elements")) {
                    var element = raw.getAsJsonObject();
                    var source = element.getAsJsonObject("element");
                    String key = source.get("location").getAsString().substring(PREFIX.length());
                    var template = templates.get(key);
                    if (template == null) {
                        try (var in = zip.getInputStream(zip.getEntry(DATA + "structure/" + key + ".nbt"))) {
                            template = new Template(key, NbtIo.readCompressed(in, NbtAccounter.create(96L << 20)));
                        }
                        templates.put(key, template);
                    }
                    choices.addAll(Collections.nCopies(element.get("weight").getAsInt(), template));
                }
            }
            String pool = name.substring(POOLS.length(), name.length()-5);
            pools.put(pool, List.copyOf(choices));
            if (choices.stream().anyMatch(t -> OMITTED.contains(t.key))) {
                var remaining = choices.stream().filter(t -> t.key.startsWith("level_0/common/")
                        && !OMITTED.contains(t.key)).toList();
                if (remaining.isEmpty()) throw new IOException("No common room replacements in " + pool);
                common.put(pool, remaining);
            }
        }
        if (templates.size() != 132 || pools.size() != 44) throw new IOException("Incomplete Vanilla Backrooms data");
        Constants.LOG.info("Vanilla Backrooms loaded {} templates from {} pools", templates.size(), pools.size());
    }

    record Socket(int x, int y, int z, String pool) {}

    // Compact the structure into palette indices, keeping each jigsaw's final block.
    // Only literal sign text is imported. Never run commands or load entities or inventories.
    static final class Template {
        final String key;
        final int width, height, anchor;
        final List<Socket> sockets;
        final boolean multiroom;
        final BlockState[][] palette;
        final short[] blocks;
        final Map<Integer, DataComponentMap> signs = new HashMap<>();
        boolean exits;

        Template(String key, CompoundTag nbt) throws IOException {
            this.key = key;
            var size = nbt.getListOrEmpty("size");
            width = size.getIntOr(0, 0);
            height = size.getIntOr(1, 0);
            if ((width != SIDE && width != 23) || size.getIntOr(2, 0) != width)
                throw new IOException("Unexpected template footprint " + key);
            var states = new ArrayList<BlockState>();
            states.add(Blocks.AIR.defaultBlockState());
            for (var raw : nbt.getListOrEmpty("palette")) states.add(block((CompoundTag)raw));
            var links = new ArrayList<Socket>();
            blocks = new short[width * width * height];
            int origin = -1;
            for (var raw : nbt.getListOrEmpty("blocks")) {
                var b = (CompoundTag)raw;
                var pos = b.getListOrEmpty("pos");
                int x = pos.getIntOr(0,-1), y = pos.getIntOr(1,-1), z = pos.getIntOr(2,-1);
                int i = b.getIntOr("state", -1) + 1;
                if (states.get(i).is(Blocks.JIGSAW)) {
                    var tag = b.getCompoundOrEmpty("nbt");
                    String pool = tag.getStringOr("pool", "");
                    if (pool.startsWith(PREFIX)) links.add(new Socket(x,y,z,pool.substring(PREFIX.length())));
                    if (tag.getStringOr("name","").equals(PREFIX + "backrooms_start")) origin = y;
                    i = states.size();
                    states.add(finalState(tag.getStringOr("final_state", "minecraft:air")));
                }
                int index = (y*width+z)*width+x;
                blocks[index] = (short)i;
                if (states.get(i).is(Blocks.STRUCTURE_VOID)) exits = true;
                if (states.get(i).getBlock() instanceof SignBlock) {
                    var tag = b.getCompoundOrEmpty("nbt");
                    var front = text(tag.getCompoundOrEmpty("front_text"));
                    if (front == null) {
                        blocks[index] = 0; // Omit the sign itself during generation.
                        continue;
                    }
                    signs.put(index, DataComponentMap.builder()
                            .set(DataComponents.SIGN_TEXT_FRONT, front)
                            .set(DataComponents.SIGN_TEXT_BACK, text(tag.getCompoundOrEmpty("back_text"))).build());
                }
            }
            if (origin < 0 || (!links.isEmpty() && links.size() != 4))
                throw new IOException("Invalid jigsaws in " + key);
            anchor = origin;
            sockets = List.copyOf(links);
            multiroom = !sockets.isEmpty() && sockets.stream().allMatch(s -> s.pool.equals("level_0/multiroom_segment"));
            palette = new BlockState[4][states.size()];
            for (int r=0; r<4; ++r) for (int i=0; i<states.size(); ++i)
                palette[r][i] = states.get(i).rotate(ROTATIONS[r]);
        }

        private SignText text(CompoundTag tag) {
            var messages = tag.getListOrEmpty("messages");
            // Translate a complete face so the translation can reflow across the four lines.
            String[] original = new String[4];
            for (int i = 0; i < 4; i++) original[i] = messages.getStringOr(i, "");
            String face = String.join("\n", original);
            // Match complete source faces from the pinned archive before applying the server language.
            String edited = switch (face) {
                // Level 0's fixed sideways arrows are replaced by direct bearings in LobbyRoutes.
                case "\nTHIS WAY\n---->\n", "\nEXIT\n------>\n", "\nEXIT\n<------\n" -> key.startsWith("level_0/") ? null : face;
                case "\nThis is\nGerald\n" -> null;
                case "\nI SAW IT\n\n" -> null;
                case "HAHAHAHAHAHAHAH\nHAHAHAHAHAHAHAH\nHAHAHAHAHAHAHAH\nHAHAHAHAHAHAHAH" -> null;
                case "\nIT HEARD ME\n\n" -> null;
                case "WE WILL BE RIGHT\nBACK AFTHER \nTHESE MESSAGES\n" -> null;
                case "\nWe apologize for\n\n" -> null;
                case "\nthe inconvenience\n\n" -> null;
                case "\nHe doesn't bite\nI swear :)\n" -> "I'm tired of\nsitting here,\nwhen will it\ngo away?";
                case "I Lied\nthe EXIT was the\nother way\n" -> "\nNo exit here\n\n";
                case "\nHELP\n\n" -> "\nWhy am I here?\n\n";
                case "\nWHERE AM I?\n\n", "\nhello?\n\n" -> "\nAnswer me\n\n";
                case "How badly do\nyou want to get\nover there?\n" -> "\nLooks like I\nwon't be back\n";
                case "You ate the Moss\n\nIt regenerated \nsomething" -> "\nAt least\nthere's food\n";
                case "Damn now you\nhave to walk\nall the way back\n" -> "\ndead end,\nfucking great\n";
                default -> face;
            };
            if (edited == null) return null;
            String[] localized = Text.tr(edited).split("\n", -1);
            if (localized.length != 4) localized = original;
            List<Component> lines = new ArrayList<>(4);
            for (String line : localized) lines.add(Component.literal(line));
            return new SignText(lines, lines, DyeColor.byName(tag.getStringOr("color", "black"), DyeColor.BLACK),
                    tag.getBooleanOr("has_glowing_text", false));
        }

        private static BlockState finalState(String state) {
            int properties = state.indexOf('[');
            var block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(properties < 0 ? state : state.substring(0, properties)));
            var result = block.defaultBlockState();
            if (properties >= 0) {
                var axis = net.minecraft.core.Direction.Axis.valueOf(state.substring(properties + 6, properties + 7).toUpperCase(Locale.ROOT));
                result = result.setValue(BlockStateProperties.AXIS, axis);
            }
            return result;
        }

        private static BlockState block(CompoundTag tag) throws IOException {
            String name = tag.getStringOr("Name", "");
            switch (name) {
                case "vanilla_backrooms:active_light":
                    return Blocks.REDSTONE_LAMP.defaultBlockState().setValue(BlockStateProperties.LIT, true);
                case "vanilla_backrooms:fake_sky": return Blocks.CONCRETE.lightBlue().defaultBlockState();
                case "vanilla_backrooms:flickering_light": name = "minecraft:redstone_lamp"; break;
                case "vanilla_backrooms:noclip_block": return Blocks.STRUCTURE_VOID.defaultBlockState();
                case "minecraft:command_block",
                     "minecraft:test_block", "minecraft:test_instance_block": return Blocks.BARRIER.defaultBlockState();
                case "minecraft:chain": name = "minecraft:iron_chain"; break;
            }
            if (!BuiltInRegistries.BLOCK.containsKey(Identifier.parse(name)))
                throw new IOException("Unknown block " + name);
            // 26.3 changed the field names used by NbtUtils.
            var converted = new CompoundTag();
            converted.putString("id", name);
            converted.put("properties", tag.getCompoundOrEmpty("Properties"));
            return NbtUtils.readBlockState(BuiltInRegistries.BLOCK, converted);
        }
    }

    record Piece(Template template, int rotation, int x, int y, int z, BitSet walls) {
        int index(int u, int v, int w) {
            int width = template.width, end = width - 1;
            int a = switch (rotation) { case 0 -> u; case 1 -> w; case 2 -> end-u; default -> end-w; };
            int b = switch (rotation) { case 0 -> w; case 1 -> end-u; case 2 -> end-w; default -> u; };
            return (v*width+b)*width+a;
        }

        BlockState state(int u, int v, int w) {
            if (walls != null && u > 0 && u < SIDE-1 && w > 0 && w < SIDE-1 && v >= 1 && v <= 4)
                return (walls.get(w*SIDE+u) ? Blocks.STRIPPED_BAMBOO_BLOCK : Blocks.CAVE_AIR).defaultBlockState();
            return template.palette[rotation][template.blocks[index(u,v,w)]];
        }
    }

    static String pool(BackroomsLevel level, long seed, int rx, int rz) {
        String prefix = "level_" + level.number + "/";
        if (rx == 0 && rz == 0) return prefix + "start";
        if (level == BackroomsLevel.GARAGE) {
            // Keep the original arrival room above. Truncating division groups rooms -5..5
            // on each axis into the central garage. Other regions keep their seeded roll.
            int regionX = rx * 3 / 16, regionZ = rz * 3 / 16;
            if (regionX == 0 && regionZ == 0) return prefix + "parking";
            if (random(seed, regionX, regionZ).nextInt(150) > 100) return prefix + "parking";
        }
        long x = (long)rx * SIDE, z = (long)rz * SIDE;
        int ring = (int)(Math.sqrt(x*x + z*z) / (level.number == 0 ? 100 : 200));
        return prefix + "ring" + Math.min(level.number == 0 ? 9 : 4, ring);
    }

    private static WorldgenRandom random(long seed, int cx, int cz) {
        var random = new WorldgenRandom(new LegacyRandomSource(0));
        random.setLargeFeatureSeed(seed, cx, cz);
        return random;
    }

    private Template draw(String key, RandomSource random) {
        var choices = pools.get(key);
        // Preserve every other seeded draw, especially the invisible exit volumes in existing chunks.
        var chosen = choices.get(random.nextInt(choices.size()));
        if (!OMITTED.contains(chosen.key)) return chosen;
        var replacements = common.get(key);
        return replacements.get(random.nextInt(replacements.size()));
    }

    // Retain the exact random stream between selecting the root and choosing its children.
    private record Selection(Template template, int rotation, RandomSource random) {
        Piece root(BackroomsLevel level) {
            var walls = level == BackroomsLevel.LOBBY && template.multiroom ? LobbyLayout.walls(random) : null;
            return new Piece(template, rotation, 0, 1 - template.anchor, 0, walls);
        }
    }

    private Selection select(BackroomsLevel level, long seed, int rx, int rz) {
        String key = pool(level, seed, rx, rz);
        boolean fixed = level == BackroomsLevel.UTILITY || key.endsWith("/parking")
                || (key.endsWith("/start") && (level == BackroomsLevel.GARAGE || level == BackroomsLevel.OFFICE));
        int rotation = fixed ? 0 : random(seed, rx*3, rz*3).nextInt(4);
        // Jigsaw selection starts from the rotated anchor's chunk.
        var rng = random(seed, rx*3 + (rotation == 1 || rotation == 2 ? 2 : 0),
                rz*3 + (rotation >= 2 ? 2 : 0));
        return new Selection(draw(key, rng), rotation, rng);
    }

    /** Route searches cover many rooms. Only exit rooms need their actual floor geometry. */
    Piece lobbyExit(long seed, int rx, int rz) {
        var selected = select(BackroomsLevel.LOBBY, seed, rx, rz);
        return selected.template.exits ? selected.root(BackroomsLevel.LOBBY) : null;
    }

    List<Piece> plan(BackroomsLevel level, long seed, int rx, int rz) {
        var selected = select(level, seed, rx, rz);
        var first = selected.root(level);
        var root = selected.template;
        if (first.walls != null || root.sockets.isEmpty()) return List.of(first);
        var result = new ArrayList<Piece>(5);
        result.add(first);
        var rng = selected.random;
        for (var link : root.sockets) {
            int x = link.x, z = link.z;
            for (int r = 0; r < selected.rotation; ++r) {
                int old = x;
                x = SIDE - 1 - z;
                z = old;
            }
            var child = draw(link.pool, rng);
            result.add(new Piece(child, rng.nextInt(4), x - 11, first.y + link.y + 1, z - 11, null));
        }
        return List.copyOf(result);
    }
}
