package com.mycompany.chatserver;

import java.nio.charset.StandardCharsets;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.SignatureException;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.KeySpec;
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
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import javax.swing.JOptionPane;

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
        /**
         * Converts a package into a raw byte array with each field being separated by a ',' delimiter.
         * @return 
         */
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

    /**
     * Creates a package based off of an AES key, initialization vector and encrypted data.
     * @param aesKey The AES key used to encrypt data.
     * @param iv The corresponding initialization vector. 
     * @param data The encrypted data.
     * @return 
     */
    
    public Pckg createPackage(byte[] aesKey, byte[] iv, byte[] data) {
        return new Pckg(Pckg.TYPE_HYBRID, aesKey, iv, data);
    }

    /**
     * Creates a package based off of an initialization vector and encrypted data.
     * @param iv The initialization vector.
     * @param data The encrypted data.
     * @return 
     */
    public Pckg createPackage(byte[] iv, byte[] data) {
        return new Pckg(Pckg.TYPE_AES, iv, data);
    }

    /**
     * Creates a package based off of raw byte data split by a ',' delimiter. 
     * @param type Whether the package stores Hybrid Encrypted or AES Encrypted Data.
     * @param raw The raw bytes to be interpreted into a package.
     * @return 
     */
    public Pckg createPackage(int type, byte[] raw) {
        return new Pckg(type, raw);
    }

    /**
     * Creates an AES key.
     * @return
     * @throws NoSuchAlgorithmException 
     */
    public SecretKey createAESKey() throws NoSuchAlgorithmException {
        KeyGenerator aesKeyGen = KeyGenerator.getInstance("AES");
        aesKeyGen.init(256);
        SecretKey key = aesKeyGen.generateKey();

        return key;
    }

    /**
     * Uses a Private Key to sign a piece of data using SHA-256 and RSA.
     * @param key The Private Key used for signing.
     * @param data The data to be signed.
     * @return 
     */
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

    /**
     * Generates a randomized salt using the SecureRandom class with a preferred length in bytes.
     * @param byteLength The length (in bytes) of the generated salt.
     * @return 
     */
    public byte[] generateSalt(int byteLength) {
        byte[] salt = new byte[byteLength];
        new SecureRandom().nextBytes(salt);
        return salt;
    }

    //with custom salt
    /**
     * Generates an AES-GCM secret key derived from a password and salt using PBKDF2.
     * @param pass The user's password
     * @param iterations The amount of iterations in the PBKDF algorithm
     * @param keyLength The length of the generated key
     * @param salt The randomized salt
     * @return 
     */
    public SecretKey generateKeyFromPassword(char[] pass, int iterations, int keyLength, byte[] salt) {
        try {
            KeySpec spec = new PBEKeySpec(pass, salt, iterations, keyLength);
            SecretKeyFactory fac = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] secretKeyBytes = fac.generateSecret(spec).getEncoded();

            return new SecretKeySpec(secretKeyBytes, "AES");
        } catch (NoSuchAlgorithmException | InvalidKeySpecException ex) {
            System.getLogger(EncryptionUtil.class.getName()).log(System.Logger.Level.ERROR, (String) null, ex);
        } finally {
            Arrays.fill(pass, '\0');
        }
        return null;
    }

    //default settings
    /**
     * Generates an AES-GCM secret key derived from a password and salt using PBKDF2 and a default of 600 000 iterations and a 256 key length with an auto-generated salt. 
     * @param pass The user's password.
     * @return 
     */
    public SecretKey generateKeyFromPassword(char[] pass) {
        try {
            KeySpec spec = new PBEKeySpec(pass, generateSalt(16), 600000, 256);
            SecretKeyFactory fac = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] secretKeyBytes = fac.generateSecret(spec).getEncoded();

            return new SecretKeySpec(secretKeyBytes, "AES");
        } catch (NoSuchAlgorithmException | InvalidKeySpecException ex) {
            System.getLogger(EncryptionUtil.class.getName()).log(System.Logger.Level.ERROR, (String) null, ex);
        } finally {
            Arrays.fill(pass, '\0');
        }
        return null;
    }
    //default+salt
    /**
     * Generates an AES-GCM secret key derived from a password and salt using PBKDF2 and a default of 600 000 iterations and a 256 key length. 
     * @param pass The user's password
     * @param salt The randomized salt
     * @return 
     */
    public SecretKey generateKeyFromPassword(char[] pass, byte[] salt) {
        try {
            KeySpec spec = new PBEKeySpec(pass, salt, 600000, 256);
            SecretKeyFactory fac = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] secretKeyBytes = fac.generateSecret(spec).getEncoded();

            return new SecretKeySpec(secretKeyBytes, "AES");
        } catch (NoSuchAlgorithmException | InvalidKeySpecException ex) {
            System.getLogger(EncryptionUtil.class.getName()).log(System.Logger.Level.ERROR, (String) null, ex);
        } finally {
            Arrays.fill(pass, '\0');
        }
        return null;
    }

    //using sha256 and signature class
    /**
     * Checks an RSA signed SHA-256 hash against received data.
     * @param pubKey The public key used in signing.
     * @param data The received data to be checked.
     * @param signedHash The signed hash of the data.
     * @return 
     */
    public boolean checkSignedHash(PublicKey pubKey, byte[] data, byte[] signedHash) {
        try {
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(pubKey);
            sig.update(data);
            return sig.verify(signedHash);

        } catch (NoSuchAlgorithmException | InvalidKeyException | SignatureException ex) {
            Logger.getLogger(EncryptionUtil.class.getName()).log(Level.SEVERE, null, ex);
        }
        return false;
    }

    /**
     * Encrypts data using a provided AES key.
     * @param aesKey The corresponding AES key.
     * @param data The data being encrypted.
     * @return
     * @throws Exception 
     */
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

    /**
     * Decrypts data using an AES key.
     * @param aesKey The corresponding AES key.
     * @param pckg The Package containing data
     * @return
     * @throws NoSuchAlgorithmException
     * @throws NoSuchPaddingException
     * @throws InvalidKeyException
     * @throws InvalidAlgorithmParameterException
     * @throws IllegalBlockSizeException
     * @throws BadPaddingException 
     */
    public byte[] aesDecrypt(SecretKey aesKey, Pckg pckg) throws NoSuchAlgorithmException, NoSuchPaddingException, InvalidKeyException, InvalidAlgorithmParameterException, IllegalBlockSizeException, BadPaddingException {
        GCMParameterSpec spec = new GCMParameterSpec(128, pckg.decIV());

        Cipher cipher = Cipher.getInstance(aesTransform);
        cipher.init(Cipher.DECRYPT_MODE, aesKey, spec);
        byte[] dataBytes = cipher.doFinal(pckg.decData());

        return dataBytes;
    }

    //Make AES Key and encrypt it with RSA
    /**
     * Encrypts data with a generated AES key that is encrypted by an RSA public key to allow for secure data transmission and stored as a Package.
     * @param rsaKey The public key used to encrypt data.
     * @param data The data being encrypted.
     * @return
     * @throws Exception 
     */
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
    /**
     * Decrypts data using a secure package containing an encrypted AES key alongside corresponding encrypted data using an RSA private key.
     * @param rsaKey The Private Key corresponding the the Public Key used in encryption.
     * @param securePackage The Package holding the encrypted data
     * @return
     * @throws Exception 
     */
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
        String data = "Hi guys!";
        char[] pass = JOptionPane.showInputDialog("Enter pass").toCharArray();

        EncryptionUtil eu = new EncryptionUtil();

        byte[] salt = eu.generateSalt(16);
        SecretKey key = eu.generateKeyFromPassword(pass, 600000, 256, salt);

        byte[] encrypt = eu.aesEncrypt(key, data.getBytes(StandardCharsets.UTF_8)).pack();

        char[] pass2 = JOptionPane.showInputDialog("re-enter pass").toCharArray();
        SecretKey key2 = eu.generateKeyFromPassword(pass2, 600000, 256, salt);
        
        byte[] decrypt = eu.aesDecrypt(key2, eu.createPackage(EncryptionUtil.Pckg.TYPE_AES, encrypt));
        System.out.println(new String(decrypt, StandardCharsets.UTF_8));
    }

}
