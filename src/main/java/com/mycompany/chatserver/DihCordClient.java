package com.mycompany.chatserver;
//saving to onedrive!!
//remember to add a timeout for public key in case user doesnt exist
//remember to add way to choose user but thats in the ui class i think

//for groups the first message is always the group Name and Owner Name
//for DMs the first message is just to initialize it so skip past it
//message types:
//0: regular text message (single person)
//1: public key reuqest
//2: receiving member list
//3: making a group
//4: receiving an AES key for a group
//5: sending and receivng group messages
//SO FAR: client signs fanout, group making and message, server doesnt write yet.
import com.mycompany.chatserver.EncryptionUtil.Pckg;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import javax.swing.JOptionPane;

public class DihCordClient {

    final public static int DM = 0;
    final public static int GROUP = 1;

    //grouping messages by dm/group (name will either be recipient chat or group ID)
    public class MessageGroup {

        String name;
        public ArrayList<String> messageDataList = new ArrayList<>();
        public ArrayList<String> messageNameList = new ArrayList<>();

        public MessageGroup(String name) {
            this.name = name;
        }
    }

    private KeyPair keypair;
    private Socket s;
    //private HashMap<String, String> messageList = new HashMap<>(); //name and message
    //message groups to store dms and groups
    public ArrayList<MessageGroup> dmList = new ArrayList<>();
    public ArrayList<MessageGroup> groupList = new ArrayList<>();

    //members (updated by server)
    private ArrayList<String> memberList = new ArrayList<>();

    private String username;
    public String serverName, serverVersion;

    private HashMap<String, String[]> groupIDMembers = new HashMap<>();
    private HashMap<String, String> groupIDName = new HashMap<>();
    private HashMap<String, String> groupIDOwner = new HashMap<>();
    private HashMap<String, SecretKey> groupIDKey = new HashMap<>();
    private HashMap<String, MessageGroup> groupIDMessageGroup = new HashMap<>();

    private ArrayList<String> groupIDs = new ArrayList<>();

    private HashMap<String, PublicKey> publicKeys = new HashMap<>(); //name and public key

    private EncryptionUtil heu = new EncryptionUtil();

    private boolean run = true; //kills the thread if false

    public DihCordClient(int port, String name) throws IOException, InterruptedException, NoSuchAlgorithmException, Exception {
        //make 3072 bit RSA key pair for stuff (cuz apparently that gives 128 bits of security which matches the 256 bit
        //AES moree.
        KeyPairGenerator keygen = KeyPairGenerator.getInstance("RSA");
        keygen.initialize(3072);
        keypair = keygen.generateKeyPair();

        //Make username (up to 8 bytes)
        username = JOptionPane.showInputDialog("Enter Username\n[A-z],[_-] MAX 30 CHARACTERS");
        while (!username.matches("^[A-Za-z0-9_ -]+$") || username.length() > 30) {
            username = JOptionPane.showInputDialog("Invalid Username, try again\n[A-z],[_- ] MAX 30 CHARACTERS");
        }

        //Convert name to bytes (and pad to 8 bytes if too short)
        byte[] user_bytes = username.getBytes(StandardCharsets.UTF_8);
        user_bytes = Arrays.copyOf(user_bytes, 30);

        //Getting public key bytes
        byte[] public_key_bytes = keypair.getPublic().getEncoded();

        //Writing Connection Data
        s = new Socket(name, port);
        DataOutputStream os = new DataOutputStream(s.getOutputStream());
        DataInputStream is = new DataInputStream(s.getInputStream());

        //write name
        os.write(user_bytes);
        //write key length
        os.writeInt(public_key_bytes.length);
        //write key
        os.write(public_key_bytes);

        os.flush();

        //get data back from the server (version, name and whatever else I add before starting the listener)
        serverName = is.readUTF(); //name
        serverVersion = is.readUTF(); //version

        System.out.println("Server Name: " + serverName + " Version: " + serverVersion);

        class MessageListener extends Thread {

            @Override
            public void run() {
                while (run) {
                    try {
                        if (is.available() <= 0) { //skip if theres no message
                            continue;
                        }

                        int messageType = is.readInt();
                        String senderName = is.readUTF();

                        System.out.println("Message Type: " + messageType + " Sender Name: " + senderName);
                        //1 = public key received, 0 = message received, 2 = member list received
                        switch (messageType) {
                            case 1 -> { //from server so no sign
                                //public key recieved.
                                int keyLength = is.readInt();
                                byte[] keyBytes = new byte[keyLength];
                                is.readFully(keyBytes);
                                PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(keyBytes));
                                publicKeys.put(senderName, key);
                            }
                            case 0 -> { //add sign
                                int dataLength = is.readInt();
                                byte[] data = new byte[dataLength]; //encyrpted data to compare sign
                                is.readFully(data);

                                int hashL = is.readInt();
                                byte[] signedHash = new byte[hashL];
                                is.readFully(signedHash);
                                //confirm signature and do other stuff so the requestPublicKey doesnt block the listener, but the message still isnt added if its inauthentic
                                new Thread() {
                                    @Override
                                    public void run() {
                                        try {
                                            boolean auth = heu.checkSignedHash(requestPublicKey(senderName), data, signedHash);
                                            System.out.println("MESSAGE SIGNATURE MATCHES?: " + auth);

                                            if (!auth) {
                                                return;
                                            }

                                            String result = new String(heu.hybridDecrypt(keypair.getPrivate(), heu.createPackage(EncryptionUtil.Pckg.TYPE_HYBRID, data)), StandardCharsets.UTF_8);
                                            addMessageEntry(DM, senderName, senderName, result);
                                            //messageNameList.add(senderName);
                                            //messageDataList.add(result); to delete if new system works
                                        } catch (Exception ex) {
                                            Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                                        }
                                    }
                                }.start();

                            }
                            case 2 -> { //from server so no sign
                                int dataLength = is.readInt();
                                byte[] data = new byte[dataLength];
                                is.readFully(data);
                                String[] results = new String(data, StandardCharsets.UTF_8).split(",");

                                //clear memberlist and refresh it by adding current members (handles joins and leaves)
                                memberList.clear();
                                memberList.addAll(Arrays.asList(results));

                                //if a group has a member not in the memberlist, remove them
                                groupIDMembers.forEach((String groupID, String[] members) -> {
                                    ArrayList<String> membersList = new ArrayList(Arrays.asList(members)); //mebers in group
                                    for (String str : membersList) {
                                        if (!memberList.contains(str)) {
                                            membersList.remove(str);
                                            System.out.println("Member: " + str + " left group: " + groupID);
                                        }
                                    }
                                    
                                    groupIDMembers.put(groupID, membersList.toArray(String[]::new));

                                    MessageGroup mGroup = groupIDMessageGroup.get(groupID);
                                    //if im the owner
                                    if (mGroup.messageDataList.get(0).equals(username)) {
                                        try {
                                            //update record for new key
                                            SecretKey newGroupKey = heu.createAESKey();
                                            groupIDKey.put(groupID, newGroupKey);
                                            //fanout new key
                                            fanOutGroupKey(groupID, groupIDMembers.get(groupID), newGroupKey);
                                            
                                        } catch (NoSuchAlgorithmException ex) {
                                            Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                                        } catch (InterruptedException ex) {
                                            Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                                        } catch (Exception ex) {
                                            Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                                        }
                                    }
                                });
                            }
                            case 3 -> { //ad sign

                                String groupName = is.readUTF(); //group name
                                String membersStr = is.readUTF();
                                String[] members = membersStr.split(", "); //group members
                                String groupID = is.readUTF(); //group id

                                int hashL = is.readInt();
                                byte[] signedHash = new byte[hashL];
                                is.readFully(signedHash);

                                //sign checking thtread
                                new Thread() {
                                    @Override
                                    public void run() {
                                        try {
                                            System.out.println("Checking Key for: " + senderName);
                                            if (!heu.checkSignedHash(requestPublicKey(senderName), membersStr.getBytes(StandardCharsets.UTF_8), signedHash)) {
                                                System.out.println("SIGN MISMATCH");
                                                return;
                                            }
                                            System.out.println("Auth passed");

                                            //store all the data (self explanatory)
                                            groupIDMembers.put(groupID, members);
                                            groupIDName.put(groupID, groupName);
                                            groupIDOwner.put(groupID, senderName);
                                            groupIDs.add(groupID);

                                            System.out.println("GROUP: " + groupName);
                                            System.out.println("OWNER: " + senderName + " SELF: " + username + " is owner?: " + senderName.equals(username));
                                            System.out.println(Arrays.toString(members));
                                            System.out.println(groupID);
                                            System.out.println("");

                                            addMessageEntry(GROUP, groupID, groupName, senderName);

                                            if (senderName.equals(username)) { //im the owner ill fan out keys
                                                System.out.println(username + " is fanning out keys.");
                                                new Thread() { //fan out in new thread to avoid holding up listening thread when requesting keys.
                                                    @Override
                                                    public void run() {
                                                        try {
                                                            SecretKey key = heu.createAESKey();
                                                            groupIDKey.put(groupID, key);
                                                            fanOutGroupKey(groupID, members, key);
                                                        } catch (NoSuchAlgorithmException ex) {
                                                            Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                                                        } catch (InterruptedException ex) {
                                                            Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                                                        } catch (Exception ex) {
                                                            Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                                                        }
                                                    }
                                                }.start();
                                            }
                                        } catch (IOException | InterruptedException ex) {
                                            Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                                        }
                                    }

                                }.start();

                            }
                            case 4 -> { //ADD SIGN NB
                                String groupID = is.readUTF();

                                int keyLength = is.readInt();
                                byte[] encryptedKey = new byte[keyLength];
                                is.readFully(encryptedKey);

                                int hashL = is.readInt();
                                byte[] signedHash = new byte[hashL];
                                is.readFully(signedHash);

                                new Thread() {
                                    @Override
                                    public void run() {
                                        try {
                                            System.out.println("Checking Key for: " + groupIDMessageGroup.get(groupID).messageDataList.get(0));
                                            if (!heu.checkSignedHash(requestPublicKey(groupIDMessageGroup.get(groupID).messageDataList.get(0)), encryptedKey, signedHash)) {
                                                System.out.println("SIGN MISMATCH");
                                                return;
                                            }
                                            System.out.println("Auth passed");

                                            byte[] keyBytes = heu.hybridDecrypt(keypair.getPrivate(), heu.createPackage(Pckg.TYPE_HYBRID, encryptedKey));
                                            SecretKey key = new SecretKeySpec(keyBytes, "AES"); //get key

                                            groupIDKey.put(groupID, key);
                                            System.out.println(username + " RECEIVED KEY FROM: " + senderName + " FOR ID: " + groupID + ": " + groupIDKey);
                                        } catch (Exception ex) {
                                            Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                                        }
                                    }
                                }.start();
                            }
                            case 5 -> {
                                String groupID = is.readUTF();

                                int dataLength = is.readInt();
                                byte[] encryptedData = new byte[dataLength];
                                is.readFully(encryptedData);

                                byte[] dataBytes = heu.aesDecrypt(groupIDKey.get(groupID), heu.createPackage(Pckg.TYPE_AES, encryptedData));
                                String data = new String(dataBytes, StandardCharsets.UTF_8);

                                int sigLength = is.readInt();
                                byte[] signature = new byte[sigLength];
                                is.readFully(signature);

                                new Thread() {
                                    @Override
                                    public void run() {
                                        try {
                                            if (!heu.checkSignedHash(requestPublicKey(senderName), encryptedData, signature)) {
                                                System.out.println("Auth failed for message type 5");
                                                return;
                                            }

                                            addMessageEntry(GROUP, groupID, senderName, data);
                                            System.out.println("MESSAGE RECEIVED FOR: " + groupID + " FROM: " + senderName + ": " + data);

                                        } catch (IOException | InterruptedException ex) {
                                            Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                                        }
                                    }
                                }.start();

                            }
                            default -> {
                            }
                        }

                    } catch (IOException | NoSuchAlgorithmException | InvalidKeySpecException ex) {
                        Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                    } catch (Exception ex) {
                        Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                    }
                }
                System.out.println("client " + username + " ended");
            }

        }
        new MessageListener().start();//start listener thread
    }

    //add code to get username too
    public PublicKey requestPublicKey(String name) throws IOException, InterruptedException {
        if (publicKeys.containsKey(name)) { //check if public key is saved first
            return publicKeys.get(name);
        }
        DataOutputStream os = new DataOutputStream(s.getOutputStream());

        os.writeInt(1); //type 1 for public key request
        os.writeUTF(name); //name matched to public key
        os.flush();

        while (!publicKeys.containsKey(name)) {
            //System.out.println("Still Waiting for key...");
            //System.out.println(publicKeys.toString());
            Thread.sleep(100);
        } //block until public key is recieved

        System.out.println("Public Key Fetched Succesfully");
        return publicKeys.get(name);
    }

    public void makeGroup(String groupName, String[] members) throws IOException {
        DataOutputStream os = new DataOutputStream(s.getOutputStream());

        os.writeInt(3); //message type create group
        os.writeUTF(username); //tell everyone the owner
        os.writeUTF(groupName);
        String groupMems = "";
        for (String s : members) {
            groupMems += s + ", ";
        }
        groupMems += username; //so youre in the group too!
        os.writeUTF(groupMems);
        //signing part
        byte[] sign = heu.sign(keypair.getPrivate(), groupMems.getBytes(StandardCharsets.UTF_8));
        os.writeInt(sign.length);
        os.write(sign);

        System.out.println("Message: 3 Username: " + username + " GroupName: " + groupName + " groupMems: " + groupMems);
    }

    public void fanOutGroupKey(String groupID, String[] members, SecretKey key) throws IOException, InterruptedException, Exception {
        System.out.println("Fan out method");

        DataOutputStream os = new DataOutputStream(s.getOutputStream());
        for (String mem : members) {
            if (mem.equals(username)) {
                continue;
            }
            System.out.println("REQUESTING PUBLIC KEY FOR FANOUT");
            PublicKey pub = requestPublicKey(mem);
            os.writeInt(4); //for fanning out key
            System.out.println("FANNING TO: " + mem);
            os.writeUTF(mem); //target for fanning
            os.writeUTF(groupID); //so recipient knows who the key is for

            Pckg encryptedKey = heu.hybridEncrypt(pub, key.getEncoded()); //encode the key to bytes and encrypt on public key of member
            System.out.println(Arrays.toString(encryptedKey.iv));
            byte[] data = encryptedKey.pack();

            os.writeInt(data.length); //to know how long the key is to like not miss data etc
            os.write(data);

            //signing part
            byte[] sign = heu.sign(keypair.getPrivate(), data); //in this case, the sign is on the encrypted key.
            os.writeInt(sign.length);
            os.write(sign);
        }
    }

    public void addMessageEntry(int type, String groupName, String messageName, String messageData) {
        //Adding entries for groups
        if (type == GROUP) {
            //for groups the first message is always the group Name and Owner Name
            if (!groupList.stream().anyMatch((x) -> { //make new group if none exist
                return x.name.equals(groupName);
            })) {
                MessageGroup group = new MessageGroup(groupName);
                group.messageNameList.add(messageName);
                group.messageDataList.add(messageData);

                groupList.add(group);
                groupIDMessageGroup.put(groupName, group);
            } else {
                groupList.forEach((x) -> { //add data to already existing group
                    if (x.name.equals(groupName)) { //if the groupName provided matches the group name inside
                        x.messageNameList.add(messageName);
                        x.messageDataList.add(messageData);
                    }
                });
            }
            return;
        }
        //adding entries for DMs
        if (!dmList.stream().anyMatch((x) -> { //make new group if none exist
            return x.name.equals(groupName);
        })) {
            MessageGroup group = new MessageGroup(groupName);
            group.messageNameList.add(messageName);
            group.messageDataList.add(messageData);

            dmList.add(group);
        } else {
            dmList.forEach((x) -> { //add data to already existing group
                if (x.name.equals(groupName)) { //if the groupName provided matches the group name inside
                    x.messageNameList.add(messageName);
                    x.messageDataList.add(messageData);
                }
            });
        }
    }

    public void makeGroupMessage(String groupID, String message) throws IOException, Exception {
        DataOutputStream os = new DataOutputStream(s.getOutputStream());

        //addMessageEntry(GROUP, groupID, username, message);
        byte[] messageBytes = message.getBytes(StandardCharsets.UTF_8);
        System.out.println("KEY: " + groupIDKey.get(groupID));
        byte[] encryptedData = heu.aesEncrypt(groupIDKey.get(groupID), messageBytes).pack();

        byte[] signature = heu.sign(keypair.getPrivate(), encryptedData); //make sig from encrypted data

        os.writeInt(5); //type
        os.writeUTF(groupID); //id to send to
        os.writeInt(encryptedData.length); //message length
        os.write(encryptedData); //data
        os.writeInt(signature.length); //sig length
        os.write(signature); //sig
    }

    public void makeMessage(String name, String message) throws IOException, Exception {
        if (message.equals("LEAVE")) { //kill thread for testing REMOVE LATER!
            run = false;
            s.close();
            return;
        }

        DataOutputStream os = new DataOutputStream(s.getOutputStream());
        System.out.println("Message Created!");

        //messageNameList.add(username); //so that it displays when you send a messaage too, not just when you receive one
        //messageDataList.add(message); //message u sent || to delete
        byte[] encryptedData = heu.hybridEncrypt(requestPublicKey(name), message.getBytes(StandardCharsets.UTF_8)).pack();

        os.writeInt(0); //type 0 for message
        os.writeUTF(name);
        os.writeInt(encryptedData.length);
        os.write(encryptedData);
        //signing part
        byte[] sign = heu.sign(keypair.getPrivate(), encryptedData); //sign encrypted data. server and receiver will check
        os.writeInt(sign.length);
        os.write(sign);

        addMessageEntry(DM, name, username, message); //store your own message in the entry under the target's name.

    }

    public ArrayList<MessageGroup> getDMMessages() {
        return dmList;
    }

    public ArrayList<MessageGroup> getGroupMessages() {
        return groupList;
    }

    public Socket getSocket() {
        return s;
    }

    public ArrayList<String> getMemberList() {
        return memberList;
    }

    public String getUsername() {
        return username;
    }

    public static void main(String[] args) throws Exception {
        //DihCordClient c = new DihCordClient(5000, "127.0.0.1");

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(3072);
        KeyPair kp = kpg.genKeyPair();

        EncryptionUtil ee = new EncryptionUtil();
        SecretKey oKey = ee.createAESKey();
        byte[] edata = ee.aesEncrypt(oKey, "skibidi".getBytes(StandardCharsets.UTF_8)).pack();

        byte[] oKeyBytes = oKey.getEncoded();
        byte[] encryptedK = ee.hybridEncrypt(kp.getPublic(), oKeyBytes).pack();

        byte[] decrypedK = ee.hybridDecrypt(kp.getPrivate(), ee.createPackage(Pckg.TYPE_HYBRID, encryptedK));
        SecretKey newKey = new SecretKeySpec(decrypedK, "AES");

        byte[] udata = ee.aesDecrypt(newKey, ee.createPackage(Pckg.TYPE_AES, edata));
        System.out.println(new String(udata, StandardCharsets.UTF_8));
    }

}
