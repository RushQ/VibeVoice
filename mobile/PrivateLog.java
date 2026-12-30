package cn.neobuddy.input;
import android.content.Context;
import android.util.AtomicFile;
import android.security.keystore.*;
import java.io.*;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

// Default local history. No backup, no transcript in preferences, and no plaintext fallback.
class PrivateLog {
    final AtomicFile file;
    final String ALIAS;
    PrivateLog(Context app){this(app,false);}
    PrivateLog(Context app,boolean draft){
        ALIAS=draft?"cn.neobuddy.local.draft.1":"cn.neobuddy.local.recent.2";
        file=new AtomicFile(new File(app.getNoBackupFilesDir(),draft?"draft.v1":"recent.v2"));
    }
    SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        if(!create)throw new IOException();
        KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).setKeySize(256).build());
        return gen.generateKey();
    }
    synchronized void wipe() throws Exception{
        file.delete();
        forgetKey();
    }
    void forgetKey() throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))ks.deleteEntry(ALIAS);
    }
    synchronized void save(byte[] plain) throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
        byte[] iv=c.getIV();if(iv.length!=12)throw new IOException();
        byte[] bytes=c.doFinal(plain);
        FileOutputStream stream=file.startWrite();
        try{stream.write(iv);stream.write(bytes);file.finishWrite(stream);}catch(Exception e){file.failWrite(stream);throw e;}
    }
    synchronized byte[] load() throws Exception{
        if(!file.getBaseFile().exists())return null;
        if(file.getBaseFile().length()>27000000)throw new IOException();
        byte[] bytes=file.readFully(); if(bytes.length<28)throw new IOException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,bytes,0,12));
        return c.doFinal(bytes,12,bytes.length-12);
    }
}