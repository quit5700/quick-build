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
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class XaeroWaypointOwnership {
    record Location(String set,int x,int y,int z) {}
    record Stamp(String set,String name,int x,int y,int z,String symbol) {
        Location location() {
            return new Location(set,x,y,z);
        }
    }

    record NodeId(int number,long sequence) {}
    record Tracked(NodeId id,Stamp waypoint) {}
    record History(List<Tracked> placed,List<Tracked> archived) {
        private static final History EMPTY=new History(List.of(),List.of());
    }

    static final class Additions {
        private record ArchivedLocation(NodeId id,Location location) {}

        private final Set<Location> known=new HashSet<>();
        private final Set<Stamp> added;
        private final Set<ArchivedLocation> archived=new HashSet<>();

        Additions(Set<Stamp> existingAdditions,Set<Stamp> legacy,List<Tracked> oldArchive) {
            added=new LinkedHashSet<>(existingAdditions);
            existingAdditions.forEach(stamp->known.add(stamp.location()));
            legacy.forEach(stamp->known.add(stamp.location()));
            oldArchive.forEach(point->archived.add(new ArchivedLocation(point.id(),point.waypoint().location())));
        }

        boolean record(NodeId id,Stamp point,Set<Location> existing) {
            Location location=point.location();
            if(archived.contains(new ArchivedLocation(id,location)) || !known.add(location))return false;
            added.add(point);
            return !existing.contains(location);
        }

        Set<Stamp> added() {
            return added;
        }
    }

    private static final Gson GSON=new Gson();

    static Path additionsFile(Path ownership) {
        return ownership.resolveSibling(ownership.getFileName().toString()+".added");
    }

    static Path historyFile(Path ownership) {
        return ownership.resolveSibling(ownership.getFileName().toString()+".history");
    }

    static History readHistory(Path file) throws IOException {
        if(!Files.exists(file))return History.EMPTY;
        try(var input=Files.newBufferedReader(file,StandardCharsets.UTF_8)){
            var history=GSON.fromJson(input,History.class);
            if(history==null || history.placed()==null || history.archived()==null)
                throw new IOException("Invalid route waypoint history");
            return history;
        } catch(JsonParseException error) {
            throw new IOException("Invalid route waypoint history",error);
        }
    }

    static Map<NodeId,Stamp> archived(History previous,Set<NodeId> placed) {
        Map<NodeId,Stamp> archived=new LinkedHashMap<>();
        for(var node:previous.archived())if(!placed.contains(node.id()))archived.put(node.id(),node.waypoint());
        for(var node:previous.placed())if(!placed.contains(node.id()))archived.putIfAbsent(node.id(),node.waypoint());
        return archived;
    }

    static void writeHistory(Path file,History history) throws IOException {
        writeJson(file,history);
    }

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
        writeJson(file,entries.toArray(Stamp[]::new));
    }

    private static void writeJson(Path file,Object content) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp=Files.createTempFile(file.getParent(),"waypoints-",".tmp");
        try {
            try(var output=Files.newBufferedWriter(temp,StandardCharsets.UTF_8)){
                GSON.toJson(content,output);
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
