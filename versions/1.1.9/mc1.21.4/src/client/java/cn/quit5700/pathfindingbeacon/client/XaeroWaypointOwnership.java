package cn.quit5700.pathfindingbeacon.client;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

final class XaeroWaypointOwnership {
    record Stamp(String set,String name,int x,int y,int z,String symbol) {}

    private static final Gson GSON=new Gson();

    private XaeroWaypointOwnership() {}

    static Path file(Path config,Path worldFile) {
        var key=UUID.nameUUIDFromBytes(worldFile.toAbsolutePath().normalize().toString()
                .getBytes(StandardCharsets.UTF_8));
        return config.resolve("quick_build").resolve("xaero-ownership").resolve(key+".json");
    }

    static boolean isOwned(Set<Stamp> known,Stamp stamp,int matches) {
        return matches==1 && known.contains(stamp);
    }

    static Set<Stamp> read(Path file) throws IOException {
        if(!Files.exists(file))return Set.of();
        try(var input=Files.newBufferedReader(file,StandardCharsets.UTF_8)){
            var entries=GSON.fromJson(input,Stamp[].class);
            if(entries==null)throw new IOException("Invalid Xaero waypoint ownership file");
            return Set.copyOf(Arrays.asList(entries));
        }catch(JsonParseException | NullPointerException error){
            throw new IOException("Invalid Xaero waypoint ownership file",error);
        }
    }

    static void write(Path file,Set<Stamp> entries) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp=Files.createTempFile(file.getParent(),"waypoints-",".tmp");
        try {
            try(var output=Files.newBufferedWriter(temp,StandardCharsets.UTF_8)){
                GSON.toJson(entries.toArray(Stamp[]::new),output);
            }
            try {
                Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            }catch(AtomicMoveNotSupportedException ignored){
                Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);
            }
        }finally{
            Files.deleteIfExists(temp);
        }
    }
}
