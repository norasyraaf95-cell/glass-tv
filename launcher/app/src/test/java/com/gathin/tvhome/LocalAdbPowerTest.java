package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.*;
import java.math.BigInteger;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
public class LocalAdbPowerTest {
    @Test public void rsaWireEncoding() throws Exception {
        KeyPairGenerator g=KeyPairGenerator.getInstance("RSA");g.initialize(2048);
        RSAPublicKey k=(RSAPublicKey)g.generateKeyPair().getPublic();
        byte[] raw=LocalAdbPower.publicKey(k);
        assertEquals(524,raw.length);
        ByteBuffer b=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(64,b.getInt());
        long inverse=Integer.toUnsignedLong(b.getInt());
        assertEquals(0xffffffffL,(inverse*(k.getModulus().longValue()&0xffffffffL))&0xffffffffL);
        BigInteger n=BigInteger.ZERO, rr=BigInteger.ZERO;
        for(int i=0;i<64;i++)n=n.or(BigInteger.valueOf(Integer.toUnsignedLong(b.getInt())).shiftLeft(32*i));
        for(int i=0;i<64;i++)rr=rr.or(BigInteger.valueOf(Integer.toUnsignedLong(b.getInt())).shiftLeft(32*i));
        assertEquals(k.getModulus(),n);
        assertEquals(BigInteger.ONE.shiftLeft(4096).mod(n),rr);
        assertEquals(k.getPublicExponent().intValue(),b.getInt());
    }
    @Test public void framingAndChecksum() throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] data=LocalAdbPower.nul("shell:reboot -p");
        LocalAdbPower.send(out,0x4e45504f,1,0,data);
        byte[] wire=out.toByteArray();
        LocalAdbPower.Packet packet=LocalAdbPower.receive(new DataInputStream(new ByteArrayInputStream(wire)));
        assertEquals(0x4e45504f,packet.cmd);
        assertEquals(1,packet.a0);
        assertArrayEquals(data,packet.data);
        wire[24]^=1;
        try{LocalAdbPower.receive(new DataInputStream(new ByteArrayInputStream(wire)));fail("checksum accepted");}
        catch(IOException expected){}
    }
}
