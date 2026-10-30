package com.mycompany.chatserver;

import java.nio.charset.StandardCharsets;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.SignatureException;
import java.util.Arrays;
import java.util.Base64;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.KeyGenerator;
import javax.crypto.NoSuchPaddingException;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public class EncryptionUtil {

    private static final String rsaTransform = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
    private static final String aesTransform = "AES/GCM/NoPadding";
    //private static final Pckg = Pckg.class;

    public String getRSATransform() {
        return rsaTransform;
    }

    public String getAESTransform() {
        return aesTransform;
    }

    public class Pckg {

        public static final int TYPE_AES = 0;
        public static final int TYPE_HYBRID = 1;

        public int type;

        public byte[] aesKey;
        public byte[] iv;
        public byte[] data;

        //Constructor for byte versions
        public Pckg(int type, byte[] aesKey, byte[] iv, byte[] data) {
            this.type = type;
            this.aesKey = aesKey;
            this.iv = iv;
            this.data = data;
        }

        public Pckg(int type, byte[] iv, byte[] data) {
            this.type = type;
            this.iv = iv;
            this.data = data;
        }

        //Constructor for raw data (will split into stuff)
        public Pckg(int type, byte[] rawBytes) {
            this.type = type;
            int arr = 0;
            //Make lengths to split raw to arrays later
            int aesLength = 0;
            int ivLength = 0;
            int dataLength = 0;

            for (int i = 0; i < rawBytes.length; i++) {
                switch (arr) {
                    case 0 -> {
                        if (rawBytes[i] != (byte) ',') {
                            aesLength++;
                        } else {
                            arr++;
                        }
                    } //xxxx,xxxx,xxxx -> length will be position of comma each time.
                    case 1 -> {
                        if (rawBytes[i] != (byte) ',') {
                            ivLength++;
                        } else {
                            arr++;
                        }
                    }
                    case 2 -> {
                        if (rawBytes[i] != (byte) ',') {
                            dataLength++;
                        } else {
                            arr++;
                        }
                    }
                    default -> {
                        break;
                    }
                }//end switch
            }//end for loop

            if (type == 1) {
                aesKey = Arrays.copyOfRange(rawBytes, 0, aesLength);
                iv = Arrays.copyOfRange(rawBytes, aesLength + 1, aesLength + ivLength + 1);
                data = Arrays.copyOfRange(rawBytes, aesLength + ivLength + 2, rawBytes.length);
            } else if (type == 0) {
                iv = Arrays.copyOfRange(rawBytes, 0, aesLength);
                data = Arrays.copyOfRange(rawBytes, aesLength + 1, aesLength + ivLength + 1);
            }

        }

        //make into one byte array seperated by ,
        public byte[] pack() {
            byte delimiter = (byte) ',';

            if (type == 1) {
                byte[] result = new byte[aesKey.length + iv.length + data.length + 2];

                System.arraycopy(aesKey, 0, result, 0, aesKey.length);
                result[aesKey.length] = delimiter;
                System.arraycopy(iv, 0, result, aesKey.length + 1, iv.length);
                result[aesKey.length + iv.length + 1] = delimiter;
                System.arraycopy(data, 0, result, aesKey.length + iv.length + 2, data.length);

                return result;
            } else if (type == 0) {
                byte[] result = new byte[iv.length + data.length + 1];

                System.arraycopy(iv, 0, result, 0, iv.length);
                result[iv.length] = delimiter;
                System.arraycopy(data, 0, result, iv.length + 1, data.length);

                return result;
            }

            return null;
        }

        public byte[] decKey() {
            return Base64.getDecoder().decode(aesKey);
        }

        public byte[] decIV() {
            return Base64.getDecoder().decode(iv);
        }

        public byte[] decData() {
            return Base64.getDecoder().decode(data);
        }
    }

    public Pckg createPackage(byte[] aesKey, byte[] iv, byte[] data) {
        return new Pckg(Pckg.TYPE_HYBRID, aesKey, iv, data);
    }

    public Pckg createPackage(byte[] iv, byte[] data) {
        return new Pckg(Pckg.TYPE_AES, iv, data);
    }

    public Pckg createPackage(int type, byte[] raw) {
        return new Pckg(type, raw);
    }

    public SecretKey createAESKey() throws NoSuchAlgorithmException {
        KeyGenerator aesKeyGen = KeyGenerator.getInstance("AES");
        aesKeyGen.init(256);
        SecretKey key = aesKeyGen.generateKey();

        return key;
    }

    public byte[] sign(PrivateKey key, byte[] data) {
        try {
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initSign(key);
            sig.update(data);
            return sig.sign();

        } catch (NoSuchAlgorithmException | InvalidKeyException | SignatureException ex) {
            Logger.getLogger(EncryptionUtil.class.getName()).log(Level.SEVERE, null, ex);
        }
        return null;
    }
    
    //using sha256 and signature class
    public boolean checkSignedHash(PublicKey pubKey, byte[] data, byte[] signedHash){
        try {
           Signature sig = Signature.getInstance("SHA256withRSA");
           sig.initVerify(pubKey);
           sig.update(data);
           return sig.verify(signedHash);
            
        } catch (NoSuchAlgorithmException | InvalidKeyException | SignatureException  ex) {
            Logger.getLogger(EncryptionUtil.class.getName()).log(Level.SEVERE, null, ex);
        }
        return false;
    }
    
    public Pckg aesEncrypt(SecretKey aesKey, byte[] data) throws Exception {
        byte[] iv = new byte[12];
        SecureRandom.getInstanceStrong().nextBytes(iv);
        byte[] iv64 = Base64.getEncoder().encode(iv);

        GCMParameterSpec spec = new GCMParameterSpec(128, iv);

        Cipher cipher = Cipher.getInstance(aesTransform);
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, spec);
        byte[] encryptedData = cipher.doFinal(data);
        byte[] encrypted64 = Base64.getEncoder().encode(encryptedData);

        return createPackage(iv64, encrypted64);
    }

    public byte[] aesDecrypt(SecretKey aesKey, Pckg pckg) throws NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        GCMParameterSpec spec = new GCMParameterSpec(128, pckg.decIV());

        Cipher cipher = Cipher.getInstance(aesTransform);
        cipher.init(Cipher.DECRYPT_MODE, aesKey, spec);
        byte[] dataBytes = cipher.doFinal(pckg.decData());

        return dataBytes;
    }

    //Make AES Key and encrypt it with RSA
    public Pckg hybridEncrypt(PublicKey rsaKey, byte[] data) throws Exception {

        //Make key (256 cuz idk)
        KeyGenerator aesKeyGen = KeyGenerator.getInstance("AES");
        aesKeyGen.init(256);
        SecretKey aesKey = aesKeyGen.generateKey();

        //Make IV
        byte[] iv = new byte[12];
        SecureRandom.getInstanceStrong().nextBytes(iv);
        byte[] iv64 = Base64.getEncoder().encode(iv);

        //Make GCM Parameters
        GCMParameterSpec gcmSpec = new GCMParameterSpec(128, iv);

        //Cipher
        Cipher aesCipher = Cipher.getInstance(aesTransform);
        aesCipher.init(Cipher.ENCRYPT_MODE, aesKey, gcmSpec);
        byte[] encryptedData = aesCipher.doFinal(data);
        byte[] encryptedData64 = Base64.getEncoder().encode(encryptedData);

        //encrypt aesKey
        byte[] aesKeyEncoded = aesKey.getEncoded();
        PublicKey publicKey = rsaKey;

        Cipher rsaCipher = Cipher.getInstance(rsaTransform);
        rsaCipher.init(Cipher.ENCRYPT_MODE, publicKey);
        byte[] encryptedAesKey = rsaCipher.doFinal(aesKeyEncoded);
        byte[] encryptedAesKey64 = Base64.getEncoder().encode(encryptedAesKey);

        Pckg pckg = new Pckg(Pckg.TYPE_HYBRID, encryptedAesKey64, iv64, encryptedData64);

        return pckg;
    }

    //do the opposite of what i just said the other thing did
    public byte[] hybridDecrypt(PrivateKey rsaKey, Pckg securePackage) throws Exception {
        byte[] encryptedAesKey = securePackage.decKey();
        byte[] iv = securePackage.decIV();
        byte[] encryptedData = securePackage.decData();

        //RSA cipher to decrupt AES key
        Cipher rsaCipher = Cipher.getInstance(rsaTransform);
        rsaCipher.init(Cipher.DECRYPT_MODE, rsaKey);
        SecretKey aesKey = new SecretKeySpec(rsaCipher.doFinal(encryptedAesKey), "AES");

        //Decrypt data with AES key
        GCMParameterSpec gcm = new GCMParameterSpec(128, iv);

        Cipher aesCipher = Cipher.getInstance(aesTransform);
        aesCipher.init(Cipher.DECRYPT_MODE, aesKey, gcm);
        byte[] dataBytes = aesCipher.doFinal(encryptedData);

        return dataBytes;
    }

    public static void main(String[] args) throws Exception {
        KeyPairGenerator keyGen = KeyPairGenerator.getInstance("RSA");
        keyGen.initialize(3072);
        KeyPair kp1 = keyGen.genKeyPair();
        
        String data = "Hi guys!";
        String data2 = "HI guys!";
        
        EncryptionUtil eu = new EncryptionUtil();

        byte[] signedHash = eu.sign(kp1.getPrivate(), data.getBytes(StandardCharsets.UTF_8));
        
        
        System.out.println(eu.checkSignedHash(kp1.getPublic(), data2.getBytes(StandardCharsets.UTF_8), signedHash));
        
    }

}
