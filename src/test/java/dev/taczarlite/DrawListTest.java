package dev.taczarlite;

import org.junit.Test;
import static org.junit.Assert.*;

public class DrawListTest {
    private final DrawList<Object,Object> list = new DrawList<>();
    private final Object a = new Object(), b = new Object();

    @Test public void fourAkInstancesShareOneCommandInMinimumGlBlock() {
        for (int i = 0; i < 4; i++) list.append(a,b,26,-1,0);
        assertEquals(1,list.size());
        assertEquals(4,list.get(0).instances);
        assertEquals(104,list.bones());
        assertFalse(list.fits(26));
        assertTrue(list.fits(24));
        list.append(b,b,24,-1,0);
        assertEquals(104,list.get(1).base);
        assertFalse(list.fits(1));
        list.clear();
        assertTrue(list.fits(128));
        assertNull(list.get(0).mesh);
        assertNull(list.get(1).type);
    }

    @Test public void splitOnTextureGeometryVisibilityAndOrder() {
        list.append(a,b,4,1,1);
        list.append(a,b,4,2,1);
        list.append(a,b,4,2,2);
        list.append(a,a,4,2,2);
        list.append(b,a,4,2,2);
        list.append(a,a,4,2,2);
        assertEquals(6,list.size());
        assertEquals(20,list.get(5).base);
    }

    @Test(expected = IllegalArgumentException.class)
    public void neverAddressBoneOutsideBlock() {
        list.append(a,b,128,0,-1);
        list.append(a,b,1,1,0);
    }

    @Test public void onlyAdjacentIdenticalMaterialsShareState() {
        Object type = new String("cutout");
        list.append(a,type,2,1,0);
        list.append(b,type,3,7,0);
        list.append(b,type,3,7,0);
        list.append(a,new String("cutout"),2,1,0);
        list.append(b,type,3,7,0);
        assertEquals(2,list.materialEnd(0));
        assertEquals(2,list.get(1).base);
        assertEquals(3,list.get(1).stride);
        assertEquals(2,list.get(1).instances);
        assertEquals(3,list.materialEnd(2));
        assertEquals(4,list.materialEnd(3));
        list.clear();
        list.append(a,type,1,1,0);
        assertEquals(1,list.materialEnd(0));
    }
}

