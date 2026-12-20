package com.mycompany.chatserver;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

public class DihCordServer {

    String SERVER_NAME = "Test";
    String SERVER_VERSION = "2.0";
    EncryptionUtil eu = new EncryptionUtil();

    private ServerSocket ss;
    //private ArrayList<Socket> socketList;

    //Hasmap to match IP (as key) to socket (as value) for routing stuff
    HashMap<String, Socket> ipSocketMap = new HashMap<>();
    //Hashmap to match IP to public key
    HashMap<String, PublicKey> ipKeyMap = new HashMap<>();
    //Hashmap to match name to the IP (and port)
    HashMap<String, String> nameIPMap = new HashMap<>();
    //Hashmap to match IP to name (like the opposite of the above one)
    HashMap<String, String> ipNameMap = new HashMap<>();
    //member list with index (total members on the server online + offline)
    ArrayList<String> names = new ArrayList<>();

    //online and offline members
    ArrayList<String> offlineNames = new ArrayList<>();
    ArrayList<String> onlineNames = new ArrayList<>();

    //group maps
    HashMap<String, String[]> groupIDMembersMap = new HashMap<>();
    HashMap<String, String> groupIDOwnerMap = new HashMap<>();

    public DihCordServer(int port) throws Exception {
        ss = new ServerSocket(port);
        //group stuff

        int groupID[] = {0};
        //Thread system, 1 thread per socket, each thread is all the logic for the socket
        class SocketListener extends Thread {

            private static ArrayList<SocketListener> instances = new ArrayList<>();

            public ArrayList<String> newNames = new ArrayList<>();
            public Socket i;

            public SocketListener(Socket i) {
                this.i = i;
                instances.add(this);
            }

            boolean run = true;

            @Override
            public void run() {
                try {
                    DataOutputStream os = new DataOutputStream(i.getOutputStream());
                    DataInputStream is = new DataInputStream(i.getInputStream());
                    //return member list and other stuff later to each socket IF there are any new members
                    new Thread() {
                        @Override
                        public void run() {
                            while (true) {
                                if (!newNames.isEmpty()) {
                                    try {
                                        os.writeInt(2);
                                        os.writeUTF("SERVER");
                                        StringBuilder sb = new StringBuilder();
                                        //make list seperated by ,
                                        for (int ii = 0; ii < names.size(); ii++) {
                                            sb.append(names.get(ii));
                                            if (ii < names.size()) {
                                                sb.append(",");
                                            }
                                        }
                                        byte[] ret = sb.toString().getBytes(StandardCharsets.UTF_8);

                                        os.writeInt(ret.length);
                                        os.write(ret);

                                        os.flush();

                                        newNames.clear(); //clear so it only updates if the list changes
                                    } catch (SocketException ex) {
                                        return;
                                    } catch (IOException ex) {
                                        Logger.getLogger(DihCordServer.class.getName()).log(Level.SEVERE, null, ex);
                                    }
                                }
                                try {
                                    Thread.sleep(100);
                                } catch (InterruptedException ex) {
                                    Logger.getLogger(DihCordServer.class.getName()).log(Level.SEVERE, null, ex);
                                }
                            }
                        }
                    }.start();

                    while (run) {
                        int messageType = is.readInt();
                        System.out.println("Message Type: " + messageType);
                        if (messageType == 0) {
                            String senderName = ipNameMap.get(i.getInetAddress().getHostAddress() + ":" + i.getPort() + ""); //person who sent message
                            String receiverName = is.readUTF(); //person who will be receiving message
                            String receiverAddress = nameIPMap.get(receiverName); //convert name to address (and port ffs)

                            //writing encrypted data
                            int dataLength = is.readInt();
                            byte[] incomingData = new byte[dataLength];
                            is.readFully(incomingData);

                            //writing signature
                            int sigLength = is.readInt();
                            byte[] sigData = new byte[sigLength];
                            is.readFully(sigData);
                            //kick socket if its doing bs
                            PublicKey socketKey = ipKeyMap.get(i.getInetAddress().getHostAddress() + ":" + i.getPort() + "");
                            if (!eu.checkSignedHash(socketKey, incomingData, sigData)) {
                                System.out.println("SIGNATURE MISMATCH KICKING SOCKET: " + i.getInetAddress().getHostAddress());
                                i.close();
                                return;
                            }

                            if (ipSocketMap.containsKey(receiverAddress)) {
                                Socket receiver = ipSocketMap.get(receiverAddress); //socket being sent to
                                DataOutputStream rOS = new DataOutputStream(receiver.getOutputStream()); //get stream of receiver

                                System.out.println("Sending Message to: " + receiverAddress);

                                rOS.writeInt(0); //message type message
                                rOS.writeUTF(senderName); //who sent the message
                                rOS.writeInt(incomingData.length); //length of data
                                rOS.write(incomingData); //data
                                rOS.writeInt(sigLength); //length of sigmature haha
                                rOS.write(sigData); //sig

                                rOS.flush();
                            }

                            System.out.println("Incoming Message");
                        } else if (messageType == 1) { //no sign
                            String targetName = is.readUTF();
                            String targetAddress = nameIPMap.get(targetName);
                            System.out.println("Requested public key for: " + targetName);

                            if (ipKeyMap.containsKey(targetAddress)) {
                                byte[] encodedKey = ipKeyMap.get(targetAddress).getEncoded();
                                os.writeInt(1); //return type is public key
                                os.writeUTF(targetName);
                                os.writeInt(encodedKey.length); //length of key
                                os.write(encodedKey);
                                System.out.println("Public key sent");
                            }

                        } else if (messageType == 3) { //making group yes sign
                            String ownerName = is.readUTF();
                            String groupName = is.readUTF();
                            String members = is.readUTF();
                            String membersArr[] = members.split(", ");

                            int sigLength = is.readInt();
                            byte[] sigData = new byte[sigLength];
                            is.readFully(sigData);

                            //kick naugty clients that are spoofing n stuff
                            PublicKey socketKey = ipKeyMap.get(i.getInetAddress().getHostAddress() + ":" + i.getPort() + "");
                            if (!eu.checkSignedHash(socketKey, members.getBytes(StandardCharsets.UTF_8), sigData)) {
                                System.out.println("SIGNATURE MISMATCH");
                                i.close();
                                return;
                            }

                            //save owner
                            groupIDOwnerMap.put(groupID[0] + "", getUsernameFromSocket(i));

                            for (String str : membersArr) {
                                if (nameIPMap.containsKey(str)) {
                                    Socket s = ipSocketMap.get(nameIPMap.get(str));

                                    DataOutputStream sOut = new DataOutputStream(s.getOutputStream());
                                    sOut.writeInt(3);
                                    sOut.writeUTF(ownerName);

                                    sOut.writeUTF(groupName);
                                    sOut.writeUTF(members);
                                    sOut.writeUTF(groupID[0] + "");

                                    sOut.writeInt(sigLength);
                                    sOut.write(sigData);

                                    groupIDMembersMap.put(groupID[0] + "", membersArr);

                                    System.out.println("SENDING GROUP TO: " + str);
                                }
                            }
                            groupID[0]++;

                        } else if (messageType == 4) { //fanning out group key
                            String receiverName = is.readUTF();
                            String groupID = is.readUTF();

                            int keyLength = is.readInt();
                            byte[] encryptedKey = new byte[keyLength];
                            is.readFully(encryptedKey); //store key of correct length in array

                            //signature stuff
                            int hashL = is.readInt();
                            byte[] signedHash = new byte[hashL];
                            is.readFully(signedHash);

                            //bs detector
                            PublicKey socketKey = ipKeyMap.get(i.getInetAddress().getHostAddress() + ":" + i.getPort() + "");
                            if (!eu.checkSignedHash(socketKey, encryptedKey, signedHash)) {
                                System.out.println("SIGNATURE MISMATCH");
                                i.close();
                                return;
                            }

                            System.out.println("RECEIVER: " + receiverName);
                            System.out.println("IP: " + nameIPMap.get(receiverName));

                            Socket receiverSocket = ipSocketMap.get(nameIPMap.get(receiverName));
                            DataOutputStream rOS = new DataOutputStream(receiverSocket.getOutputStream());

                            rOS.writeInt(4);
                            rOS.writeUTF(ipNameMap.get(i.getInetAddress().getHostAddress() + ":" + i.getPort() + ""));//write sender's name
                            rOS.writeUTF(groupID);
                            rOS.writeInt(keyLength);
                            rOS.write(encryptedKey);
                            rOS.writeInt(hashL);
                            rOS.write(signedHash);

                        } else if (messageType == 5) {
                            String groupID = is.readUTF();

                            byte[] encryptedData = new byte[is.readInt()];
                            is.readFully(encryptedData);

                            byte[] signature = new byte[is.readInt()];
                            is.readFully(signature);

                            //bs detector
                            PublicKey socketKey = ipKeyMap.get(i.getInetAddress().getHostAddress() + ":" + i.getPort() + "");
                            if (!eu.checkSignedHash(socketKey, encryptedData, signature)) {
                                System.out.println("SIGNATURE MISMATCH");
                                i.close();
                                return;
                            }
                            String sender = getUsernameFromSocket(i);
                            if (!Arrays.asList(groupIDMembersMap.get(groupID)).contains(sender)) {
                                System.out.println("non member tried to send to group");
                                return;
                            }

                            //send to every group member
                            for (String member : groupIDMembersMap.get(groupID)) {
                                Socket memS = ipSocketMap.get(nameIPMap.get(member));
                                DataOutputStream memOS = new DataOutputStream(memS.getOutputStream());

                                memOS.writeInt(5); //msg type
                                memOS.writeUTF(ipNameMap.get(i.getInetAddress().getHostAddress() + ":" + i.getPort() + "")); //sender
                                memOS.writeUTF(groupID); //id of group
                                memOS.writeInt(encryptedData.length); //data length
                                memOS.write(encryptedData); //data
                                memOS.writeInt(signature.length);//sig lenght
                                memOS.write(signature); //sig
                            }

                        } else if (messageType == 6) {
                            String groupID = is.readUTF();
                            String groupName = is.readUTF();
                            String groupMems = is.readUTF();

                            int sigLength = is.readInt();
                            byte[] signature = new byte[sigLength];
                            is.readFully(signature);

                            //bs detector
                            PublicKey socketKey = ipKeyMap.get(i.getInetAddress().getHostAddress() + ":" + i.getPort() + "");
                            if (!eu.checkSignedHash(socketKey, (groupName + groupMems).getBytes(StandardCharsets.UTF_8), signature)) {
                                System.out.println("SIGNATURE MISMATCH");
                                i.close();
                                return;
                            }

                            String sender = getUsernameFromSocket(i);
                            if (!Arrays.asList(groupIDMembersMap.get(groupID)).contains(sender)) {
                                System.out.println("non member tried to send to group");
                                return;
                            }

                            System.out.println("Writing message 6 to: " + Arrays.toString(groupIDMembersMap.get(groupID)));

                            ArrayList<String> originalMembers = new ArrayList(Arrays.asList(groupIDMembersMap.get(groupID)));
                            ArrayList<String> newMembers = new ArrayList(Arrays.asList(groupMems.split(", ")));

                            //detects added members
                            ArrayList<String> addedMembers = new ArrayList(newMembers.stream().filter((member) -> {
                                return !(originalMembers.contains(member)); //detects by checking when a anew name appears
                            }).toList());

                            ArrayList<String> removedMembers = new ArrayList(originalMembers.stream().filter((member) -> {
                                return !newMembers.contains(member);
                            }).toList());

                            //sp that the message is sent to ALL original members (including ones that have to leave) and new ones.
                            ArrayList<String> newMemberList = new ArrayList<>();
                            newMemberList.addAll(originalMembers);
                            newMemberList.addAll(addedMembers);
                            newMemberList.removeAll(removedMembers);

                            System.out.println("Removed Members: " + removedMembers);
                            System.out.println("Updated Members: " + newMemberList);

                            //to ensure owner adds group
                            //TODO ensure client side verificaiton for member adding
                            //checks if user is owner 
                            if (removedMembers.size() > 1 && !getUsernameFromSocket(i).equals(groupIDOwnerMap.get(groupID))) {
                                System.out.println("Non owner removing members");
                                return;
                            }
                            //allows non owners to leave
                            if (!removedMembers.isEmpty() && !removedMembers.getFirst().equals(getUsernameFromSocket(i))) {
                                System.out.println("Non owner removing 1 member but not self");
                                return;
                            }
                            //checks if adder is owner
                            if (!addedMembers.isEmpty() && !getUsernameFromSocket(i).equals(groupIDOwnerMap.get(groupID))) {
                                System.out.println("Non owner adding members");
                                return;
                            }

                            addedMembers.addAll(originalMembers);
                            System.out.println("Added Members: " + addedMembers);

                            groupIDMembersMap.put(groupID, newMemberList.toArray(String[]::new));

                            for (String member : addedMembers) {
                                Socket memS = ipSocketMap.get(nameIPMap.get(member));
                                DataOutputStream memOS = new DataOutputStream(memS.getOutputStream());

                                memOS.writeInt(6);
                                memOS.writeUTF(ipNameMap.get(i.getInetAddress().getHostAddress() + ":" + i.getPort() + "")); //name of sender
                                memOS.writeUTF(groupID);
                                memOS.writeUTF(groupName);
                                memOS.writeUTF(groupMems);
                                memOS.writeInt(sigLength);
                                memOS.write(signature);

                            }

                        }
                        Thread.sleep(100);
                    }
                } catch (SocketException | EOFException ex/*| NullPointerException ex*/) { //detect when socket disconnects
                    System.out.println("Socket Disconnected!");
                    //remove socket from members list etc.
                    String socketIP = i.getInetAddress().getHostAddress() + ":" + i.getPort();
                    String socketName = ipNameMap.get(socketIP);

                    //remove socket from all arrays etc.
                    ipSocketMap.remove(socketIP);
                    ipKeyMap.remove(socketIP);
                    nameIPMap.remove(socketName);
                    ipNameMap.remove(socketIP);
                    names.remove(socketName);
                    offlineNames.add(socketName); //add offline socket to the offline names list
                    onlineNames.remove(socketName);

                    instances.remove(this); //remove myself from all the other instances

                    System.out.println("Offline: " + offlineNames);

                    groupIDMembersMap.forEach((groupID, members) -> { //loop through every group
                        if (Arrays.stream(members).anyMatch((x) -> {//check if members in group contain my name
                            return x.equals(socketName);
                        })) {
                            String[] newMembers = Arrays.stream(members).filter((x) -> { //filter out my own name from the stream
                                return !x.equals(socketName);
                            }).toArray(String[]::new);
                            groupIDMembersMap.put(groupID, newMembers); //update with new names in group
                        }
                    });

                    instances.forEach((instance) -> { //loop through every single socketListener(all the clients)
                        names.forEach((x) -> { //add every single name to the newNames part of every instance (socket)
                            instance.newNames.add(x);
                        });
                    });

                    try {
                        i.close(); //close socket to free resources
                    } catch (IOException ex1) {
                    }
                    //run=false;

                } catch (IOException | InterruptedException ex) {
                    Logger.getLogger(DihCordServer.class.getName()).log(Level.SEVERE, null, ex);
                }

            }
        }

        //Thread that accepts everything and adds it to the arraylist for reading and stuff
        class AcceptThread extends Thread {

            private ServerSocket ss;
            private final ArrayList<SocketListener> socketListeners = new ArrayList<>();

            public AcceptThread(ServerSocket ss) {
                this.ss = ss;
            }

            @Override
            public void run() {
                while (true) {
                    try {
                        Socket s = ss.accept();

                        DataInputStream is = new DataInputStream(s.getInputStream());
                        DataOutputStream os = new DataOutputStream(s.getOutputStream());

                        //---receiving user data from the socket (reading)---
                        //get name
                        byte[] username = new byte[30];
                        is.readFully(username);
                        String usernameUTF = new String(username, StandardCharsets.UTF_8).replace("\0", ""); //FIXME use .readUTF

                        //TODO add joining authentication for returning sockets
                        System.out.println("Online Names: " + onlineNames);

                        //get public key
                        int keyLength = is.readInt();
                        byte[] key = new byte[keyLength];
                        is.readFully(key);
                        PublicKey tempKey = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(key));
                        
                        //verification
                        byte[] challenge = new byte[32];
                        new SecureRandom().nextBytes(challenge);
                        //encrypt challenge with pub key
                        byte[] encryptedChallenge = eu.hybridEncrypt(tempKey, challenge).pack(); //use stored key if user exists or shared key if not
                        //write challenge
                        os.writeInt(encryptedChallenge.length);
                        os.write(encryptedChallenge);
                        //read response
                        int returnedChallengeL = is.readInt();
                        byte[] returnedChallenge = new byte[returnedChallengeL];
                        is.readFully(returnedChallenge);
                        
                        //verify keypair matches
                        if (Arrays.equals(returnedChallenge, challenge)) {
                            System.out.println("Private and Public Key Match");
                        } else {
                            System.out.println("Client: " + usernameUTF + " failed (Key mismatch). Rejecting..");
                            os.writeByte(0); //mismatch
                            s.close();
                            continue;
                        }
                        //verify name matches key if name exists
                        if (nameIPMap.containsKey(usernameUTF)) {
                            String ip = nameIPMap.get(usernameUTF);
                            if (!Arrays.equals(tempKey.getEncoded(), ipKeyMap.get(ip).getEncoded())) {
                                System.out.println("Name: " + usernameUTF + " already exists.");
                                os.writeByte(2); //bad name
                                s.close();
                                continue;
                            }
                        }
                        os.writeByte(1); //success
                        
                        //all the putting once the socket is verified
                        //put IP 
                        ipSocketMap.put(s.getInetAddress().getHostAddress() + ":" + s.getPort() + "", s);
                        //put name
                        nameIPMap.put(usernameUTF, s.getInetAddress().getHostAddress() + ":" + s.getPort() + ""); //both so you can get
                        ipNameMap.put(s.getInetAddress().getHostAddress() + ":" + s.getPort(), usernameUTF);//ip from name and name from ip
                        names.add(usernameUTF);//add to names
                        //put online member
                        onlineNames.add(usernameUTF);
                        offlineNames.remove(usernameUTF);
                        //put pub key
                        ipKeyMap.put(s.getInetAddress().getHostAddress() + ":" + s.getPort() + "", tempKey);

                        //---sending data to the socket (writing)---
                        //return server name
                        os.writeUTF(SERVER_NAME);
                        //write server version
                        os.writeUTF(SERVER_VERSION);
                        //write server image icon TODO
                        //os.write(key);

                        //return member list and other stuff later
                        os.writeInt(2);
                        os.writeUTF("SERVER");
                        StringBuilder sb = new StringBuilder();
                        //make list seperated by ,
                        for (int i = 0; i < names.size(); i++) {
                            sb.append(names.get(i));
                            if (i < names.size()) {
                                sb.append(",");
                            }
                        }
                        byte[] ret = sb.toString().getBytes(StandardCharsets.UTF_8);

                        os.writeInt(ret.length);
                        os.write(ret);

                        os.flush();

                        //Start listening for messages from socket on thread after initial handshake
                        SocketListener sL = new SocketListener(s);
                        socketListeners.add(sL);
                        sL.start();

                        //add all names to new names on EVERY thread   
                        //deletes all dead (disconnected) listenres
                        socketListeners.removeIf((x) -> {
                            return !x.isAlive();
                        });
                        //updates list for all alive listeners seperately to avoid Conc. Mod. Exception
                        socketListeners.forEach((listener) -> {
                            names.forEach((name) -> {
                                listener.newNames.add(name);
                            });
                        });

                        System.out.println("Address: " + s.getInetAddress().getHostAddress() + ":" + s.getPort() + "\nName: " + usernameUTF + "\nKey: " + ipKeyMap.get(s.getInetAddress().getHostAddress() + ":" + s.getPort() + ""));
                        Thread.sleep(100);
                    } catch (InterruptedException | IOException | NoSuchAlgorithmException | InvalidKeySpecException ex) {
                        Logger.getLogger(DihCordServer.class.getName()).log(Level.SEVERE, null, ex);
                    } catch (Exception ex) {
                        System.getLogger(DihCordServer.class.getName()).log(System.Logger.Level.ERROR, (String) null, ex);
                    }
                }
            }

        }
        new AcceptThread(ss).start(); //accept sockets, get their Public Key and Username to store to the HashMap
    }

    public String getUsernameFromSocket(Socket s) {
        String address = s.getInetAddress().getHostAddress() + ":" + s.getPort() + "";
        return ipNameMap.get(address);
    }

    public static void main(String[] args) throws IOException, InterruptedException, Exception {

        DihCordServer sss = new DihCordServer(5000);

    }

}

/*

If a member leaves the group, the old key will be discarded and a new one will be shared.
 */
