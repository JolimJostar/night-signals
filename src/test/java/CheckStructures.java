import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import com.mars.serversidehorror.SavedDataHorror;

import com.mars.serversidehorror.ManualCommands;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.CommandSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.Vec2;

public final class CheckStructures {
    private static void checkCommands() throws Exception {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        ManualCommands.register(dispatcher);
        var op = new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, 2,
                "test", Component.literal("test"), null, null);
        var root = dispatcher.getRoot().getChild("horror");
        if (root.getChildren().size()!=24 || root.canUse(op.withPermission(0))) throw new AssertionError();
        for (var event : root.getChildren()) {
            var parsed = dispatcher.parse("horror "+event.getName(),op);
            if (parsed.getReader().canRead() || parsed.getContext().getCommand()==null)
                throw new AssertionError(event.getName());
        }
        for (String extra : new String[]{"trap 1","trap 4","join Alex","head Alex","starer Alex"}) {
            var parsed = dispatcher.parse("horror "+extra,op);
            if (parsed.getReader().canRead() || parsed.getContext().getCommand()==null)
                throw new AssertionError(extra);
        }
        if (!dispatcher.parse("horror trap 5",op).getReader().canRead()) throw new AssertionError();
        if (dispatcher.execute("horror help",op.withSuppressedOutput())!=1) throw new AssertionError();
        System.out.println("Command syntax, help, permission gate and trap bounds passed.");
    }
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        checkCommands();
        var data = new SavedDataHorror();
        data.addMessage("one");
        data.addMessage("one");
        data.addMessage("two");
        data.setLongNight(true);
        var restored = SavedDataHorror.load(data.save(new CompoundTag()));
        if (!restored.getLongNight() || restored.getPlayerMessages().size() != 2)
            throw new AssertionError("Persistence failed");
        Path base = Path.of("src/main/resources/data/serversidehorror");
        int count = 0;
        try (var paths = Files.walk(base.resolve("structures"))) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".nbt")).toList()) {
                CompoundTag nbt = NbtIo.readCompressed(path.toFile());
                var palette = nbt.getList("palette", Tag.TAG_COMPOUND);
                for (int i = 0; i < palette.size(); ++i) {
                    var entry = palette.getCompound(i);
                    var id = new ResourceLocation(entry.getString("Name"));
                    var block = BuiltInRegistries.BLOCK.getOptional(id).orElseThrow(() -> new AssertionError(id));
                    var props = entry.getCompound("Properties");
                    for (var key : props.getAllKeys()) {
                        var prop = block.getStateDefinition().getProperty(key);
                        if (prop == null || prop.getValue(props.getString(key)).isEmpty())
                            throw new AssertionError(path + " invalid " + entry);
                    }
                }
                var template = new StructureTemplate();
                template.load(BuiltInRegistries.BLOCK.asLookup(), nbt);
                var entries = nbt.getList("blocks", Tag.TAG_COMPOUND);
                Set<String> positions = new HashSet<>();
                for (int i = 0; i < entries.size(); ++i) {
                    var b = entries.getCompound(i);
                    if (!positions.add(b.get("pos").toString())) throw new AssertionError(path);
                    var pool = b.getCompound("nbt").getString("pool");
                    if (pool.startsWith("serversidehorror:") &&
                        !Files.exists(base.resolve("worldgen/template_pool/" + pool.split(":")[1] + ".json")))
                        throw new AssertionError(pool);
                }
                count++;
            }
        }
        if (count != 46) throw new AssertionError("Unexpected structure count " + count);
        System.out.println("Loaded " + count + " templates and verified saved data.");
    }
}
