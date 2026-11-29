/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.mycompany.chatserver;

import com.formdev.flatlaf.FlatLightLaf;
import com.mycompany.chatserver.DihCordClient.MessageGroup;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JDialog;
import javax.swing.JToggleButton;

/**
 *
 * @author Alex's Account
 */
public class AddGroupMembersPopup extends AddChatPopup {

    MessageGroup currentGroup;
    String groupID;

    public AddGroupMembersPopup(JDialog parent, boolean modal, DihCordClient client, Color globalFontColour, MessageGroup currentGroup, String groupID) {
        super(client,globalFontColour,parent,modal);
        this.currentGroup = currentGroup;
        this.groupID = groupID;
        getConfirmButton().setText("Add");
        
                //for showing a new member 
        ArrayList[] names = {new ArrayList<String>()};
        ArrayList[] newNames = {new ArrayList<String>()};
        new Thread() {
            @Override
            public void run() {
                while (true) {
                    if (client == null) {
                        try {
                            Thread.sleep(100);
                        } catch (InterruptedException ex) {
                            Logger.getLogger(DihCordClientUI.class.getName()).log(Level.SEVERE, null, ex);
                        }
                        continue;
                    }
                    //adds a new JToggleButton with the coressponding members (ignoring the user themselves)
                    
                    //removes already in-grouo members from being shown
                    newNames[0] = new ArrayList<>(client.getMemberList());
                    newNames[0].removeIf((Object name)->{
                        List<String> members = Arrays.asList(client.getGroupIDMembers().get(groupID));
                        return members.contains((String) name);
                    });
                    
                    for (String i : (ArrayList<String>) newNames[0]) { //check for new names added to add to
                        if (!names[0].contains(i) && !i.equals(client.getUsername())) { //names list and add a button for it
                            names[0].add(i);
                            JToggleButton btn = new JToggleButton(i);

                            btn.setPreferredSize(new Dimension(200, 50));
                            btn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));

                            getUsersList().add(btn);
                            getUsersScrollPane().revalidate();
                            getUsersScrollPane().repaint();
                        }
                    }

                    //removeif that replaces old iterating logic that causes errors
                    names[0].removeIf((name) -> {
                        return !newNames[0].contains(name) && !name.equals(client.getUsername());
                    });
                    //delete all buttons that leave
                    names[0].forEach((name) -> {
                        new ArrayList(Arrays.asList(getUsersList().getComponents())).removeIf((button) -> {
                            return ((JToggleButton) button).getText().equals(name);
                        });
                    });

                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ex) {
                        Logger.getLogger(DihCordClientUI.class.getName()).log(Level.SEVERE, null, ex);
                    }
                }
            }
        }.start();
    }

    @Override
    public void addMembers(ActionEvent e) {
        try {
            //to remember all buttons toggled to make a group
            ArrayList<String> toggledButtons = new ArrayList<>();
            for (Component i : super.getUsersList().getComponents()) {
                JToggleButton current = (JToggleButton) i;
                if (current.isSelected()) {
                    toggledButtons.add(current.getText());
                }
            }
            
            String[] arr1 = client.getGroupIDMembers().get(groupID);
            String[] arr2 = toggledButtons.toArray(String[]::new);
            
            String[] resultArray = new String[arr1.length + arr2.length];
            //concat 2 arrays
            System.arraycopy(arr1, 0, resultArray,0, arr1.length);
            System.arraycopy(arr2, 0, resultArray, arr1.length, arr2.length);
            //send update message out
            client.updateGroup(groupID, currentGroup.messageNameList.get(0), resultArray); //FIXME currently putting in the name here changes the gorup id and not the name???

        } catch (IOException ex) {
            Logger.getLogger(AddGroupMembersPopup.class.getName()).log(Level.SEVERE, null, ex);
        } finally {
            this.dispose();
        }
    }

    public static void main(String args[]) {
        /* Set the Nimbus look and feel */
        //<editor-fold defaultstate="collapsed" desc=" Look and feel setting code (optional) ">
        /* If Nimbus (introduced in Java SE 6) is not available, stay with the default look and feel.
         * For details see http://download.oracle.com/javase/tutorial/uiswing/lookandfeel/plaf.html 
         */
        FlatLightLaf.setup(); //</editor-fold>

        /* Create and display the dialog */
        java.awt.EventQueue.invokeLater(() -> {
            AddChatPopup dialog = new AddGroupMembersPopup(null, true, null, null, null, null);
            dialog.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosing(java.awt.event.WindowEvent e) {
                    System.exit(0);
                }
            });
            dialog.setVisible(true);
        });
    }

}
