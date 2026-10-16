/******************************************************************************
 * Product: iDempiere ERP & CRM Smart Business Solution                       *
 * Copyright (C) 1999-2012 ComPiere, Inc. All Rights Reserved.                *
 * This program is free software, you can redistribute it and/or modify it    *
 * under the terms version 2 of the GNU General Public License as published   *
 * by the Free Software Foundation. This program is distributed in the hope   *
 * that it will be useful, but WITHOUT ANY WARRANTY, without even the implied *
 * warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.           *
 * See the GNU General Public License for more details.                       *
 * You should have received a copy of the GNU General Public License along    *
 * with this program, if not, write to the Free Software Foundation, Inc.,    *
 * 59 Temple Place, Suite 330, Boston, MA 02111-1307 USA.                     *
 *****************************************************************************/
package org.riskora.request.model;

import java.math.BigDecimal;
import org.compiere.model.*;
import org.compiere.util.KeyNamePair;

/** Generated Interface for RKR_Request_Effect
 *  @author iDempiere (generated)
 *  @version Release 12
 */
@SuppressWarnings("all")
public interface I_RKR_Request_Effect
{

    /** TableName=RKR_Request_Effect */
    public static final String Table_Name = "RKR_Request_Effect";

    /** AD_Table_ID=1506091 */
    public static final int Table_ID = MTable.getTable_ID(Table_Name);

    KeyNamePair Model = new KeyNamePair(Table_ID, Table_Name);

    /** AccessLevel = 3 - Client - Org */
    BigDecimal accessLevel = BigDecimal.valueOf(3);

    /** Column name RKR_Request_Effect_ID */
    public static final String COLUMNNAME_RKR_Request_Effect_ID = "RKR_Request_Effect_ID";
    public int getRKR_Request_Effect_ID();

    /** Column name RKR_Request_Effect_UU */
    public static final String COLUMNNAME_RKR_Request_Effect_UU = "RKR_Request_Effect_UU";
    public void setRKR_Request_Effect_UU (String RKR_Request_Effect_UU);
    public String getRKR_Request_Effect_UU();

    /** Column name Name */
    public static final String COLUMNNAME_Name = "Name";
    public void setName (String Name);
    public String getName();

    /** Column name RKR_Request_Transition_ID */
    public static final String COLUMNNAME_RKR_Request_Transition_ID = "RKR_Request_Transition_ID";
    public void setRKR_Request_Transition_ID (int RKR_Request_Transition_ID);
    public int getRKR_Request_Transition_ID();

    /** Column name SeqNo */
    public static final String COLUMNNAME_SeqNo = "SeqNo";
    public void setSeqNo (int SeqNo);
    public int getSeqNo();

    /** Column name RKR_EffectType */
    public static final String COLUMNNAME_RKR_EffectType = "RKR_EffectType";
    public void setRKR_EffectType (String RKR_EffectType);
    public String getRKR_EffectType();

    /** Column name RKR_TargetScope */
    public static final String COLUMNNAME_RKR_TargetScope = "RKR_TargetScope";
    public void setRKR_TargetScope (String RKR_TargetScope);
    public String getRKR_TargetScope();

    /** Column name R_Status_ID */
    public static final String COLUMNNAME_R_Status_ID = "R_Status_ID";
    public void setR_Status_ID (int R_Status_ID);
    public int getR_Status_ID();

    /** Column name RKR_RoutingMode */
    public static final String COLUMNNAME_RKR_RoutingMode = "RKR_RoutingMode";
    public void setRKR_RoutingMode (String RKR_RoutingMode);
    public String getRKR_RoutingMode();

    /** Column name R_Group_ID */
    public static final String COLUMNNAME_R_Group_ID = "R_Group_ID";
    public void setR_Group_ID (int R_Group_ID);
    public int getR_Group_ID();

    /** Column name R_Category_ID */
    public static final String COLUMNNAME_R_Category_ID = "R_Category_ID";
    public void setR_Category_ID (int R_Category_ID);
    public int getR_Category_ID();

    /** Column name AD_Role_ID */
    public static final String COLUMNNAME_AD_Role_ID = "AD_Role_ID";
    public void setAD_Role_ID (int AD_Role_ID);
    public int getAD_Role_ID();

    /** Column name RKR_NotifyChannel */
    public static final String COLUMNNAME_RKR_NotifyChannel = "RKR_NotifyChannel";
    public void setRKR_NotifyChannel (String RKR_NotifyChannel);
    public String getRKR_NotifyChannel();

    /** Column name RKR_NotifyRecipient */
    public static final String COLUMNNAME_RKR_NotifyRecipient = "RKR_NotifyRecipient";
    public void setRKR_NotifyRecipient (String RKR_NotifyRecipient);
    public String getRKR_NotifyRecipient();

    /** Column name R_MailText_ID */
    public static final String COLUMNNAME_R_MailText_ID = "R_MailText_ID";
    public void setR_MailText_ID (int R_MailText_ID);
    public int getR_MailText_ID();

    /** Column name RKR_Message */
    public static final String COLUMNNAME_RKR_Message = "RKR_Message";
    public void setRKR_Message (String RKR_Message);
    public String getRKR_Message();

    /** Column name RKR_DocGeneratorKey */
    public static final String COLUMNNAME_RKR_DocGeneratorKey = "RKR_DocGeneratorKey";
    public void setRKR_DocGeneratorKey (String RKR_DocGeneratorKey);
    public String getRKR_DocGeneratorKey();

    /** Column name RKR_ValidateRule */
    public static final String COLUMNNAME_RKR_ValidateRule = "RKR_ValidateRule";
    public void setRKR_ValidateRule (String RKR_ValidateRule);
    public String getRKR_ValidateRule();

    /** Column name RKR_ValidateMessage */
    public static final String COLUMNNAME_RKR_ValidateMessage = "RKR_ValidateMessage";
    public void setRKR_ValidateMessage (String RKR_ValidateMessage);
    public String getRKR_ValidateMessage();

    /** Column name RKR_ColumnName */
    public static final String COLUMNNAME_RKR_ColumnName = "RKR_ColumnName";
    public void setRKR_ColumnName (String RKR_ColumnName);
    public String getRKR_ColumnName();

    /** Column name RKR_NewValue */
    public static final String COLUMNNAME_RKR_NewValue = "RKR_NewValue";
    public void setRKR_NewValue (String RKR_NewValue);
    public String getRKR_NewValue();

    /** Column name Description */
    public static final String COLUMNNAME_Description = "Description";
    public void setDescription (String Description);
    public String getDescription();
}
