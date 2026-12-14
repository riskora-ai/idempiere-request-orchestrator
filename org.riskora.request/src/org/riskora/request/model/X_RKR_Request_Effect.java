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
/** Generated Model - DO NOT CHANGE */
package org.riskora.request.model;

import java.sql.ResultSet;
import java.util.Properties;
import org.compiere.model.*;

/** Generated Model for RKR_Request_Effect
 *  @author iDempiere (generated)
 *  @version Release 12 - $Id$ */
@org.adempiere.base.Model(table="RKR_Request_Effect")
public class X_RKR_Request_Effect extends PO implements I_RKR_Request_Effect, I_Persistent
{

	private static final long serialVersionUID = 20261015L;

    /** Standard Constructor */
    public X_RKR_Request_Effect (Properties ctx, int RKR_Request_Effect_ID, String trxName)
    {
      super (ctx, RKR_Request_Effect_ID, trxName);
    }

    /** Standard Constructor */
    public X_RKR_Request_Effect (Properties ctx, int RKR_Request_Effect_ID, String trxName, String ... virtualColumns)
    {
      super (ctx, RKR_Request_Effect_ID, trxName, virtualColumns);
    }

    /** Standard Constructor */
    public X_RKR_Request_Effect (Properties ctx, String RKR_Request_Effect_UU, String trxName)
    {
      super (ctx, RKR_Request_Effect_UU, trxName);
    }

    /** Standard Constructor */
    public X_RKR_Request_Effect (Properties ctx, String RKR_Request_Effect_UU, String trxName, String ... virtualColumns)
    {
      super (ctx, RKR_Request_Effect_UU, trxName, virtualColumns);
    }

    /** Load Constructor */
    public X_RKR_Request_Effect (Properties ctx, ResultSet rs, String trxName)
    {
      super (ctx, rs, trxName);
    }

    /** AccessLevel
      * @return 3 - Client - Org
      */
    protected int get_AccessLevel()
    {
      return accessLevel.intValue();
    }

    /** Load Meta Data */
    protected POInfo initPO (Properties ctx)
    {
      POInfo poi = POInfo.getPOInfo (ctx, Table_ID, get_TrxName());
      return poi;
    }

    public String toString()
    {
      StringBuilder sb = new StringBuilder ("X_RKR_Request_Effect[")
        .append(get_ID()).append(",Name=").append(getName()).append("]");
      return sb.toString();
    }

	/** Set Transition Effect.
		@param RKR_Request_Effect_ID Ordered effect of a transition
	*/
	public void setRKR_Request_Effect_ID (int RKR_Request_Effect_ID)
	{
		if (RKR_Request_Effect_ID < 1)
			set_ValueNoCheck (COLUMNNAME_RKR_Request_Effect_ID, null);
		else
			set_ValueNoCheck (COLUMNNAME_RKR_Request_Effect_ID, Integer.valueOf(RKR_Request_Effect_ID));
	}

	/** Get Transition Effect.
		@return Ordered effect of a transition
	  */
	public int getRKR_Request_Effect_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_RKR_Request_Effect_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set RKR_Request_Effect_UU.
		@param RKR_Request_Effect_UU RKR_Request_Effect_UU
	*/
	public void setRKR_Request_Effect_UU (String RKR_Request_Effect_UU)
	{
		set_Value (COLUMNNAME_RKR_Request_Effect_UU, RKR_Request_Effect_UU);
	}

	/** Get RKR_Request_Effect_UU.
		@return RKR_Request_Effect_UU	  */
	public String getRKR_Request_Effect_UU()
	{
		return (String)get_Value(COLUMNNAME_RKR_Request_Effect_UU);
	}

	/** Set Name.
		@param Name Alphanumeric identifier of the entity
	*/
	public void setName (String Name)
	{
		set_Value (COLUMNNAME_Name, Name);
	}

	/** Get Name.
		@return Alphanumeric identifier of the entity
	  */
	public String getName()
	{
		return (String)get_Value(COLUMNNAME_Name);
	}

	/** Set Request Transition.
		@param RKR_Request_Transition_ID Parent transition
	*/
	public void setRKR_Request_Transition_ID (int RKR_Request_Transition_ID)
	{
		if (RKR_Request_Transition_ID < 1)
			set_Value (COLUMNNAME_RKR_Request_Transition_ID, null);
		else
			set_Value (COLUMNNAME_RKR_Request_Transition_ID, Integer.valueOf(RKR_Request_Transition_ID));
	}

	/** Get Request Transition.
		@return Parent transition
	  */
	public int getRKR_Request_Transition_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_RKR_Request_Transition_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set SeqNo.
		@param SeqNo Execution order
	*/
	public void setSeqNo (int SeqNo)
	{
		set_Value (COLUMNNAME_SeqNo, Integer.valueOf(SeqNo));
	}

	/** Get SeqNo.
		@return Execution order
	  */
	public int getSeqNo()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_SeqNo);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** SET_STATUS = SET_STATUS */
	public static final String RKR_EFFECTTYPE_SetStatus = "SET_STATUS";
	/** REASSIGN = REASSIGN */
	public static final String RKR_EFFECTTYPE_Reassign = "REASSIGN";
	/** CREATE_CHILD = CREATE_CHILD */
	public static final String RKR_EFFECTTYPE_CreateChild = "CREATE_CHILD";
	/** NOTIFY = NOTIFY */
	public static final String RKR_EFFECTTYPE_Notify = "NOTIFY";
	/** GENERATE_DOC = GENERATE_DOC */
	public static final String RKR_EFFECTTYPE_GenerateDoc = "GENERATE_DOC";
	/** VALIDATE = VALIDATE */
	public static final String RKR_EFFECTTYPE_Validate = "VALIDATE";
	/** UPDATE_FIELD = UPDATE_FIELD */
	public static final String RKR_EFFECTTYPE_UpdateField = "UPDATE_FIELD";
	/** Set Effect Type.
		@param RKR_EffectType Effect type (closed vocabulary)
	*/
	public void setRKR_EffectType (String RKR_EffectType)
	{
		set_Value (COLUMNNAME_RKR_EffectType, RKR_EffectType);
	}

	/** Get Effect Type.
		@return Effect type (closed vocabulary)
	  */
	public String getRKR_EffectType()
	{
		return (String)get_Value(COLUMNNAME_RKR_EffectType);
	}

	/** CURRENT = CURRENT */
	public static final String RKR_TARGETSCOPE_Current = "CURRENT";
	/** PARENT = PARENT */
	public static final String RKR_TARGETSCOPE_Parent = "PARENT";
	/** CHILD = CHILD */
	public static final String RKR_TARGETSCOPE_Child = "CHILD";
	/** Set Target Scope.
		@param RKR_TargetScope Which request the effect applies to
	*/
	public void setRKR_TargetScope (String RKR_TargetScope)
	{
		set_Value (COLUMNNAME_RKR_TargetScope, RKR_TargetScope);
	}

	/** Get Target Scope.
		@return Which request the effect applies to
	  */
	public String getRKR_TargetScope()
	{
		return (String)get_Value(COLUMNNAME_RKR_TargetScope);
	}

	/** Set Status.
		@param R_Status_ID Target status (SET_STATUS / initial status of the child)
	*/
	public void setR_Status_ID (int R_Status_ID)
	{
		if (R_Status_ID < 1)
			set_Value (COLUMNNAME_R_Status_ID, null);
		else
			set_Value (COLUMNNAME_R_Status_ID, Integer.valueOf(R_Status_ID));
	}

	/** Get Status.
		@return Target status (SET_STATUS / initial status of the child)
	  */
	public int getR_Status_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_R_Status_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** FIXED = FIXED */
	public static final String RKR_ROUTINGMODE_Fixed = "FIXED";
	/** PROMPT = PROMPT */
	public static final String RKR_ROUTINGMODE_Prompt = "PROMPT";
	/** Set Routing Mode.
		@param RKR_RoutingMode FIXED (targets below) or PROMPT (asked at runtime)
	*/
	public void setRKR_RoutingMode (String RKR_RoutingMode)
	{
		set_Value (COLUMNNAME_RKR_RoutingMode, RKR_RoutingMode);
	}

	/** Get Routing Mode.
		@return FIXED (targets below) or PROMPT (asked at runtime)
	  */
	public String getRKR_RoutingMode()
	{
		return (String)get_Value(COLUMNNAME_RKR_RoutingMode);
	}

	/** Set Group.
		@param R_Group_ID Target group (FIXED routing)
	*/
	public void setR_Group_ID (int R_Group_ID)
	{
		if (R_Group_ID < 1)
			set_Value (COLUMNNAME_R_Group_ID, null);
		else
			set_Value (COLUMNNAME_R_Group_ID, Integer.valueOf(R_Group_ID));
	}

	/** Get Group.
		@return Target group (FIXED routing)
	  */
	public int getR_Group_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_R_Group_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set Category.
		@param R_Category_ID Target category/team (FIXED routing)
	*/
	public void setR_Category_ID (int R_Category_ID)
	{
		if (R_Category_ID < 1)
			set_Value (COLUMNNAME_R_Category_ID, null);
		else
			set_Value (COLUMNNAME_R_Category_ID, Integer.valueOf(R_Category_ID));
	}

	/** Get Category.
		@return Target category/team (FIXED routing)
	  */
	public int getR_Category_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_R_Category_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set Role.
		@param AD_Role_ID Target role (FIXED routing)
	*/
	public void setAD_Role_ID (int AD_Role_ID)
	{
		if (AD_Role_ID < 0)
			set_Value (COLUMNNAME_AD_Role_ID, null);
		else
			set_Value (COLUMNNAME_AD_Role_ID, Integer.valueOf(AD_Role_ID));
	}

	/** Get Role.
		@return Target role (FIXED routing)
	  */
	public int getAD_Role_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_AD_Role_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** EMA = EMA */
	public static final String RKR_NOTIFYCHANNEL_EMail = "EMA";
	/** WPP = WPP */
	public static final String RKR_NOTIFYCHANNEL_WhatsApp = "WPP";
	/** INT = INT */
	public static final String RKR_NOTIFYCHANNEL_Internal = "INT";
	/** Set Notification Channel.
		@param RKR_NotifyChannel Channel (NOTIFY effect)
	*/
	public void setRKR_NotifyChannel (String RKR_NotifyChannel)
	{
		set_Value (COLUMNNAME_RKR_NotifyChannel, RKR_NotifyChannel);
	}

	/** Get Notification Channel.
		@return Channel (NOTIFY effect)
	  */
	public String getRKR_NotifyChannel()
	{
		return (String)get_Value(COLUMNNAME_RKR_NotifyChannel);
	}

	/** RESPONSIBLE = RESPONSIBLE */
	public static final String RKR_NOTIFYRECIPIENT_Responsible = "RESPONSIBLE";
	/** GROUP = GROUP */
	public static final String RKR_NOTIFYRECIPIENT_Group = "GROUP";
	/** ROLE = ROLE */
	public static final String RKR_NOTIFYRECIPIENT_Role = "ROLE";
	/** CREATOR = CREATOR */
	public static final String RKR_NOTIFYRECIPIENT_Creator = "CREATOR";
	/** PARTNER = PARTNER */
	public static final String RKR_NOTIFYRECIPIENT_Partner = "PARTNER";
	/** Set Recipient.
		@param RKR_NotifyRecipient Recipient (NOTIFY effect)
	*/
	public void setRKR_NotifyRecipient (String RKR_NotifyRecipient)
	{
		set_Value (COLUMNNAME_RKR_NotifyRecipient, RKR_NotifyRecipient);
	}

	/** Get Recipient.
		@return Recipient (NOTIFY effect)
	  */
	public String getRKR_NotifyRecipient()
	{
		return (String)get_Value(COLUMNNAME_RKR_NotifyRecipient);
	}

	/** Set Mail Template.
		@param R_MailText_ID E-mail template (NOTIFY)
	*/
	public void setR_MailText_ID (int R_MailText_ID)
	{
		if (R_MailText_ID < 1)
			set_Value (COLUMNNAME_R_MailText_ID, null);
		else
			set_Value (COLUMNNAME_R_MailText_ID, Integer.valueOf(R_MailText_ID));
	}

	/** Get Mail Template.
		@return E-mail template (NOTIFY)
	  */
	public int getR_MailText_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_R_MailText_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set Message.
		@param RKR_Message Message template with {{var}} placeholders (NOTIFY)
	*/
	public void setRKR_Message (String RKR_Message)
	{
		set_Value (COLUMNNAME_RKR_Message, RKR_Message);
	}

	/** Get Message.
		@return Message template with {{var}} placeholders (NOTIFY)
	  */
	public String getRKR_Message()
	{
		return (String)get_Value(COLUMNNAME_RKR_Message);
	}

	/** Set Document Generator.
		@param RKR_DocGeneratorKey Document generator key (GENERATE_DOC)
	*/
	public void setRKR_DocGeneratorKey (String RKR_DocGeneratorKey)
	{
		set_Value (COLUMNNAME_RKR_DocGeneratorKey, RKR_DocGeneratorKey);
	}

	/** Get Document Generator.
		@return Document generator key (GENERATE_DOC)
	  */
	public String getRKR_DocGeneratorKey()
	{
		return (String)get_Value(COLUMNNAME_RKR_DocGeneratorKey);
	}

	/** Set Validation Rule.
		@param RKR_ValidateRule Condition that must hold (VALIDATE); aborts the action if it fails
	*/
	public void setRKR_ValidateRule (String RKR_ValidateRule)
	{
		set_Value (COLUMNNAME_RKR_ValidateRule, RKR_ValidateRule);
	}

	/** Get Validation Rule.
		@return Condition that must hold (VALIDATE); aborts the action if it fails
	  */
	public String getRKR_ValidateRule()
	{
		return (String)get_Value(COLUMNNAME_RKR_ValidateRule);
	}

	/** Set Validation Message.
		@param RKR_ValidateMessage Message shown when VALIDATE fails
	*/
	public void setRKR_ValidateMessage (String RKR_ValidateMessage)
	{
		set_Value (COLUMNNAME_RKR_ValidateMessage, RKR_ValidateMessage);
	}

	/** Get Validation Message.
		@return Message shown when VALIDATE fails
	  */
	public String getRKR_ValidateMessage()
	{
		return (String)get_Value(COLUMNNAME_RKR_ValidateMessage);
	}

	/** Set Column.
		@param RKR_ColumnName Target column (UPDATE_FIELD)
	*/
	public void setRKR_ColumnName (String RKR_ColumnName)
	{
		set_Value (COLUMNNAME_RKR_ColumnName, RKR_ColumnName);
	}

	/** Get Column.
		@return Target column (UPDATE_FIELD)
	  */
	public String getRKR_ColumnName()
	{
		return (String)get_Value(COLUMNNAME_RKR_ColumnName);
	}

	/** Set New Value.
		@param RKR_NewValue New value (UPDATE_FIELD)
	*/
	public void setRKR_NewValue (String RKR_NewValue)
	{
		set_Value (COLUMNNAME_RKR_NewValue, RKR_NewValue);
	}

	/** Get New Value.
		@return New value (UPDATE_FIELD)
	  */
	public String getRKR_NewValue()
	{
		return (String)get_Value(COLUMNNAME_RKR_NewValue);
	}

	/** Set Description.
		@param Description Optional short description of the record
	*/
	public void setDescription (String Description)
	{
		set_Value (COLUMNNAME_Description, Description);
	}

	/** Get Description.
		@return Optional short description of the record
	  */
	public String getDescription()
	{
		return (String)get_Value(COLUMNNAME_Description);
	}
}
