package com.mycompany.chatserver;
//saving to onedrive!!
//remember to add a timeout for public key in case user doesnt exist
//remember to add way to choose user but thats in the ui class i think

//message types:
//0: regular text message (single person)
//1: public key reuqest
//2: receiving member list
//3: making a group
//4: receiving an AES key for a group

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
import javax.swing.JOptionPane;

public class DihCordClient {

    private KeyPair keypair;
    private Socket s;
    //private HashMap<String, String> messageList = new HashMap<>(); //name and message
    private ArrayList<String> messageDataList = new ArrayList<>();
    private ArrayList<String> messageNameList = new ArrayList<>();
    //usernames
    private ArrayList<String> memberList = new ArrayList<>();

    private String username;
    public String serverName, serverVersion;
    
    private HashMap<String, String[]> groupIDMembers = new HashMap<>();
    private HashMap<String, String> groupIDName = new HashMap<>();
    private HashMap<String, String> groupIDOwner = new HashMap<>();
    private HashMap<String, SecretKey> groupIDKey = new HashMap<>();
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
                            case 1 -> {
                                //public key recieved.
                                int keyLength = is.readInt();
                                byte[] keyBytes = new byte[keyLength];
                                is.readFully(keyBytes);
                                PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(keyBytes));
                                publicKeys.put(senderName, key);
                            }
                            case 0 -> {
                                int dataLength = is.readInt();
                                byte[] data = new byte[dataLength];
                                is.readFully(data);
                                String result = heu.hybridDecrypt(keypair.getPrivate(), heu.createPackage(EncryptionUtil.Pckg.TYPE_HYBRID,data));
                                messageNameList.add(senderName);
                                messageDataList.add(result);
                            }
                            case 2 -> {
                                int dataLength = is.readInt();
                                byte[] data = new byte[dataLength];
                                is.readFully(data);
                                String[] results = new String(data, StandardCharsets.UTF_8).split(",");

                                //clear memberlist and refresh it by adding current members (handles joins and leaves)
                                memberList.clear();
                                memberList.addAll(Arrays.asList(results));
                            } case 3 -> {
                                String groupName = is.readUTF(); //group name
                                String[] members = is.readUTF().split(", "); //group members
                                String groupID = is.readUTF(); //group id
                                //store all the data (self explanatory)
                                groupIDMembers.put(groupID, members);
                                groupIDName.put(groupID, groupName);
                                groupIDOwner.put(groupID, senderName);
                                groupIDs.add(groupID);
                                
                                System.out.println("GROUP: " + groupName);
                                System.out.println(Arrays.toString(members));
                                System.out.println(groupID);
                                System.out.println("");
                            }
                            default -> {
                            }
                        }

                    } catch (IOException | InterruptedException | NoSuchAlgorithmException | InvalidKeySpecException ex) {
                        Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                    } catch (Exception ex) {
                        Logger.getLogger(DihCordClient.class.getName()).log(Level.SEVERE, null, ex);
                    }
                }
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
    
    public void makeGroup(String groupName, String[] members) throws IOException{
        DataOutputStream os = new DataOutputStream(s.getOutputStream());
        
        os.writeInt(3); //message type create group
        os.writeUTF(username); //tell everyone the owner
        os.writeUTF(groupName);
        String groupMems = "";
        for (String s : members){
            groupMems += ", " + s;
        }
        groupMems += ", " + username; //so youre in the group too!
        os.writeUTF(groupMems);
        
        System.out.println("Message: 3 Username: " + username + " GroupName: " + groupName + " groupMems: " + groupMems);
    }

    public void makeMessage(String name, String message) throws IOException, Exception {
        if (message.equals("LEAVE")) { //kill thread for testing REMOVE LATER!
            run = false;
            s.close();
            return;
        }
        
        DataOutputStream os = new DataOutputStream(s.getOutputStream());
        System.out.println("Message Created!");
        messageNameList.add(username); //so that it displays when you send a messaage too, not just when you receive one
        messageDataList.add(message); //message u sent

        byte[] encryptedData = heu.hybridEncrypt(requestPublicKey(name), message.getBytes(StandardCharsets.UTF_8)).pack();

        os.writeInt(0); //type 0 for message
        os.writeUTF(name);
        os.writeInt(encryptedData.length);
        os.write(encryptedData);
    }

    public ArrayList[] getMessages() {
        ArrayList[] messageList = {messageNameList, messageDataList};
        return messageList;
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
        DihCordClient c = new DihCordClient(5000, "127.0.0.1");
    }

}
