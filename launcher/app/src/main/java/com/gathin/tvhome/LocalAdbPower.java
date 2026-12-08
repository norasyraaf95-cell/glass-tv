package com.gathin.tvhome;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.util.concurrent.atomic.AtomicBoolean;

/** Opt-in, local-only ADB power client. No listener, no general shell UI, no background polling.
 * The OS must authenticate the host RSA key; never change ADB settings or bypass its prompt.
 * The initial authorization connection cannot execute a power command. */
final class LocalAdbPower {
    private static final String ALIAS = "asynan_local_power_v1";
    private static final int CNXN=0x4e584e43, AUTH=0x48545541, OPEN=0x4e45504f,
            OKAY=0x59414b4f, CLSE=0x45534c43, WRTE=0x45545257;
    private static final int VERSION=0x01000000, MAX=4096;
    private static final AtomicBoolean BUSY=new AtomicBoolean();
    // DER DigestInfo prefix for a precomputed SHA-1 challenge (ADB uses RSA_sign NID_sha1).
    private static final byte[] SHA1_DER={0x30,0x21,0x30,0x09,0x06,0x05,0x2b,0x0e,0x03,0x02,0x1a,0x05,0x00,0x04,0x14};
    interface Status { void show(String text); }

    static boolean begin(boolean restart, Status status) {
        if(!BUSY.compareAndSet(false,true))return false;
        Thread worker=new Thread(()->{
            try { run(restart,status); }
            catch(SocketTimeoutException e) { status.show("ADB authorization or response timed out. Try again."); }
            catch(LinkageError e) {
                android.util.Log.e("Asynan.Power","Android runtime compatibility error",e);
                status.show("Local power incompatible with this Android runtime.");
            }
            catch(Exception e) {
                android.util.Log.w("Asynan.Power","Local power request failed",e);
                status.show("Local power unavailable. Check ADB debugging and authorization.");
            } finally { BUSY.set(false); }
        },"Asynan-LocalPower");
        worker.start();
        return true;
    }

    private static void run(boolean restart,Status status) throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if(!store.containsAlias(ALIAS)){
            KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA","AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN)
                    .setKeySize(2048).setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build());
            generator.generateKeyPair();
        }
        PrivateKey key=(PrivateKey)store.getKey(ALIAS,null);
        RSAPublicKey pub=(RSAPublicKey)store.getCertificate(ALIAS).getPublicKey();
        try(Socket sock=new Socket()){
            sock.connect(new InetSocketAddress("127.0.0.1",5555),2500);
            sock.setSoTimeout(8000);
            DataInputStream in=new DataInputStream(sock.getInputStream());
            OutputStream out=sock.getOutputStream();
            send(out,CNXN,VERSION,MAX,nul("host::"));
            boolean signed=false, offered=false;
            for(int i=0;i<4;i++){
                Packet p=receive(in);
                if(p.cmd==CNXN){
                    if(!signed)throw new IOException("ADB did not require RSA authentication");
                    if(offered){
                        status.show("ADB authorized. Select the power action and Confirm again.");
                        return; // initial approval is never a delayed reboot
                    }
                    execute(sock,in,out,restart,status);
                    return;
                }
                if(p.cmd!=AUTH || p.a0!=1 || p.data.length!=20 || offered)
                    throw new IOException("Unexpected ADB authentication response");
                if(!signed){
                    Signature sign=Signature.getInstance("NONEwithRSA");
                    sign.initSign(key);
                    sign.update(SHA1_DER);
                    sign.update(p.data);
                    send(out,AUTH,2,0,sign.sign());
                    signed=true;
                }else{
                    status.show("Allow USB debugging for Asynan Local Power on your TV. Enable Always allow if available.");
                    sock.setSoTimeout(90000);
                    String encoded=Base64.encodeToString(publicKey(pub),Base64.NO_WRAP);
                    send(out,AUTH,3,0,nul(encoded+" Asynan-Local-Power@localhost"));
                    offered=true;
                }
            }
            throw new IOException("ADB authorization incomplete");
        }
    }

    /** The only two allowed commands. No string supplied by intents, UI or network. */
    private static void execute(Socket sock,DataInputStream in,OutputStream out,boolean restart,Status status) throws IOException {
        sock.setSoTimeout(8000);
        send(out,OPEN,1,0,nul(restart?"shell:reboot":"shell:reboot -p"));
        Packet p=receive(in);
        if(p.cmd!=OKAY || p.a1!=1 || p.a0==0)throw new IOException("ADB rejected power command");
        int remote=p.a0;
        StringBuilder response=new StringBuilder();
        try{
            for(int i=0;i<8;i++){
                p=receive(in);
                if(p.a0!=remote || p.a1!=1)throw new IOException("Unexpected ADB stream");
                if(p.cmd==CLSE){
                    try{send(out,CLSE,1,remote,new byte[0]);}catch(IOException ignored){}
                    if(response.length()>0)throw new IOException("Power command returned output");
                    status.show("Power command sent.");
                    return;
                }
                if(p.cmd==WRTE){
                    response.append(new String(p.data,StandardCharsets.UTF_8));
                    send(out,OKAY,1,remote,new byte[0]);
                }else throw new IOException("Unexpected ADB stream command");
            }
            throw new IOException("Unexpected power response");
        }catch(EOFException e){
            if(response.length()>0)throw new IOException("Power command returned output");
            // The daemon can disappear while the accepted shutdown request is running.
            // This is not proof of shutdown; the subsequent boot reason is the test.
            status.show("Power command accepted.");
        }
    }

    static byte[] publicKey(RSAPublicKey key){
        BigInteger n=key.getModulus();
        if(n.bitLength()!=2048)throw new IllegalArgumentException("ADB requires 2048-bit RSA");
        BigInteger r=BigInteger.ONE.shiftLeft(2048), word=BigInteger.ONE.shiftLeft(32);
        ByteBuffer b=ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64);
        b.putInt(n.mod(word).modInverse(word).negate().mod(word).intValue());
        putWords(b,n);
        putWords(b,r.multiply(r).mod(n));
        // BigInteger.intValueExact is Android API 31, not supported on API 29.
        BigInteger exponent=key.getPublicExponent();
        if(exponent.signum()<=0 || exponent.bitLength()>31)
            throw new IllegalArgumentException("Unsupported RSA exponent");
        b.putInt(exponent.intValue());
        return b.array();
    }

    private static void putWords(ByteBuffer b,BigInteger value){
        for(int i=0;i<64;i++){b.putInt(value.intValue());value=value.shiftRight(32);}
    }

    static byte[] nul(String s){return (s+"\0").getBytes(StandardCharsets.UTF_8);}
    static int checksum(byte[] data){int sum=0;for(byte b:data)sum+=b&255;return sum;}
    static void send(OutputStream out,int cmd,int a0,int a1,byte[] data) throws IOException{
        if(data.length>MAX)throw new IOException("ADB payload too large");
        ByteBuffer b=ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(cmd).putInt(a0).putInt(a1).putInt(data.length).putInt(checksum(data)).putInt(cmd^0xffffffff);
        out.write(b.array());out.write(data);out.flush();
    }
    static Packet receive(DataInputStream in) throws IOException{
        byte[] header=new byte[24];in.readFully(header);
        ByteBuffer b=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int cmd=b.getInt(),a0=b.getInt(),a1=b.getInt(),length=b.getInt(),sum=b.getInt(),magic=b.getInt();
        if(magic!=(cmd^0xffffffff)||length<0||length>MAX)throw new IOException("Invalid ADB header");
        byte[] data=new byte[length];in.readFully(data);
        if(sum!=checksum(data) && !(cmd==CNXN && a0>=0x01000001 && sum==0))
            throw new IOException("Invalid ADB checksum");
        return new Packet(cmd,a0,a1,data);
    }
    static final class Packet{
        final int cmd,a0,a1;final byte[] data;
        Packet(int cmd,int a0,int a1,byte[] data){this.cmd=cmd;this.a0=a0;this.a1=a1;this.data=data;}
    }
    private LocalAdbPower(){}
}
