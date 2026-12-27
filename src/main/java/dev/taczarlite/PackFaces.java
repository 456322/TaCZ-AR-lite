package dev.taczarlite;

import com.tacz.guns.client.model.bedrock.BedrockPolygon;
import org.joml.Vector3f;

/** TaCZ's baked cube faces are immutable. Never mutate them or replace the pack's vertex consumer. */
public final class PackFaces {
    private PackFaces() {}

    public static BedrockPolygon[] filter(BedrockPolygon[] faces) {
        int keep = 0;
        for (var face : faces) if (!collapsed(face)) ++keep;
        if (keep == faces.length) return faces;
        var result = new BedrockPolygon[keep];
        int i = 0;
        for (var face : faces) if (!collapsed(face)) result[i++] = face;
        return result;
    }

    private static boolean collapsed(BedrockPolygon face) {
        if (face == null || face.vertices.length != 4) return false;
        var v = face.vertices;
        return collapsed(v[0].pos, v[1].pos, v[2].pos, v[3].pos);
    }

    static boolean collapsed(Vector3f a, Vector3f b, Vector3f c, Vector3f d) {
        return repeated(a, b, c) && repeated(c, d, a);
    }

    private static boolean repeated(Vector3f a, Vector3f b, Vector3f c) {
        return a.equals(b) || b.equals(c) || c.equals(a);
    }
}
