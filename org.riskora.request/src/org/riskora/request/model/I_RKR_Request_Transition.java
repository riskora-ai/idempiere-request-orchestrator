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

/** Generated Interface for RKR_Request_Transition
 *  @author iDempiere (generated)
 *  @version Release 12
 */
@SuppressWarnings("all")
public interface I_RKR_Request_Transition
{

    /** TableName=RKR_Request_Transition */
    public static final String Table_Name = "RKR_Request_Transition";

    /** AD_Table_ID=1506090 */
    public static final int Table_ID = MTable.getTable_ID(Table_Name);

    KeyNamePair Model = new KeyNamePair(Table_ID, Table_Name);

    /** AccessLevel = 3 - Client - Org */
    BigDecimal accessLevel = BigDecimal.valueOf(3);

    /** Column name RKR_Request_Transition_ID */
    public static final String COLUMNNAME_RKR_Request_Transition_ID = "RKR_Request_Transition_ID";
    /** Get Transicao de Solicitacao */
    public int getRKR_Request_Transition_ID();

    /** Column name RKR_Request_Transition_UU */
    public static final String COLUMNNAME_RKR_Request_Transition_UU = "RKR_Request_Transition_UU";
    public void setRKR_Request_Transition_UU (String RKR_Request_Transition_UU);
    public String getRKR_Request_Transition_UU();

    /** Column name Name */
    public static final String COLUMNNAME_Name = "Name";
    public void setName (String Name);
    public String getName();

    /** Column name R_RequestType_ID */
    public static final String COLUMNNAME_R_RequestType_ID = "R_RequestType_ID";
    public void setR_RequestType_ID (int R_RequestType_ID);
    public int getR_RequestType_ID();

    /** Column name R_Status_ID */
    public static final String COLUMNNAME_R_Status_ID = "R_Status_ID";
    public void setR_Status_ID (int R_Status_ID);
    public int getR_Status_ID();

    /** Column name RKR_ActionCode */
    public static final String COLUMNNAME_RKR_ActionCode = "RKR_ActionCode";
    public void setRKR_ActionCode (String RKR_ActionCode);
    public String getRKR_ActionCode();

    /** Column name SeqNo */
    public static final String COLUMNNAME_SeqNo = "SeqNo";
    public void setSeqNo (int SeqNo);
    public int getSeqNo();

    /** Column name RKR_AvailableLogic */
    public static final String COLUMNNAME_RKR_AvailableLogic = "RKR_AvailableLogic";
    public void setRKR_AvailableLogic (String RKR_AvailableLogic);
    public String getRKR_AvailableLogic();

    /** Column name RKR_ConfirmPrompt */
    public static final String COLUMNNAME_RKR_ConfirmPrompt = "RKR_ConfirmPrompt";
    public void setRKR_ConfirmPrompt (String RKR_ConfirmPrompt);
    public String getRKR_ConfirmPrompt();

    /** Column name Description */
    public static final String COLUMNNAME_Description = "Description";
    public void setDescription (String Description);
    public String getDescription();
}
