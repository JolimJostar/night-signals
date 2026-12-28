import org.geysermc.geyser.level.particle.ParticleMapping;
import org.geysermc.geyser.level.particle.ParticleRandomization;
import org.geysermc.mcprotocollib.protocol.data.game.level.particle.*;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundLevelParticlesPacket;
import org.geysermc.geyser.shaded.org.cloudburstmc.protocol.bedrock.packet.LevelEventPacket;
import org.cloudburstmc.math.vector.Vector3f;
import com.google.gson.*;
import java.util.Random;
import java.nio.file.*;

public class DustProbe {
    static final Random rng = new Random(42);
    static final ParticleMapping mapping = ParticleMapping.builtIn(ParticleType.DUST);
    static LevelEventPacket event(int rgb, float radius, boolean forced, boolean show, int n, Vector3f pos) {
        var data = new DustParticleData(rgb,radius);
        var packet = new ClientboundLevelParticlesPacket(new Particle(ParticleType.DUST,data),forced,show,
           pos.getX(),pos.getY(),pos.getZ(),0,0,0,0,0,0,n,ClientboundLevelParticlesPacket.RandomizationType.DEFAULT);
        return (LevelEventPacket) mapping.mapParticle(null,data).apply(ParticleRandomization.ofPacket(packet,rng));
    }
    public static void main(String[] args) throws Exception {
        var p=Vector3f.from(1.25f,64.5f,-8.125f);
        var ref=event(0xde125c,1,false,false,1,p);
        System.out.println("Reference "+ref);
        for(boolean forced:new boolean[]{false,true}) for(boolean show:new boolean[]{false,true}) for(float scale:new float[]{.2f,1f,3.5f}) {
           if(!ref.equals(event(0xde125c,scale,forced,show,1,p))) throw new AssertionError("dust changed");
        }
        System.out.println("PASS: same Bedrock event for all 12 size/flag combinations");
        var masks=JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonArray();
        for(int id:new int[]{1,3,4,6,7}) {
           var design=masks.get(id-1).getAsJsonObject();
           int total=0,one=0;
           for(var cell:design.getAsJsonArray("points")) {
              var c=cell.getAsJsonObject();
              int rgb=c.get("c").getAsInt();
              float r=c.has("r")?c.get("r").getAsFloat():1f;
              var point=Vector3f.from(c.get("x").getAsFloat(),64-c.get("y").getAsFloat(),2f);
              int n=id==1?(rgb==0xffffff?100:50):id==7?(r>1.4?9:5):13;
              boolean renew=id!=1&&id!=7&&c.get("t").getAsInt()<=1;
              for(int count:renew?new int[]{n,8}:new int[]{n}) {
                 var a=event(rgb,r,true,false,1,point);
                 if(a.getData()!=rgb||!a.getPosition().equals(point)) throw new AssertionError("color/position");
                 one++;
                 for(int k=0;k<Math.min(100,count);k++){
                    if(!a.equals(event(rgb,r,false,false,count,point)))throw new AssertionError("position moved");
                    total++;
                 }
              }
           }
           System.out.printf("%d %s: %d events at original counts, %d at one per position per wave%n",id,design.get("name").getAsString(),total,one);
        }
    }
}
