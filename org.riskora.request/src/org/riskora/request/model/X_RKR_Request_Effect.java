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

	/** Set Efeito de Transicao.
		@param RKR_Request_Effect_ID Efeito ordenado de uma transicao
	*/
	public void setRKR_Request_Effect_ID (int RKR_Request_Effect_ID)
	{
		if (RKR_Request_Effect_ID < 1)
			set_ValueNoCheck (COLUMNNAME_RKR_Request_Effect_ID, null);
		else
			set_ValueNoCheck (COLUMNNAME_RKR_Request_Effect_ID, Integer.valueOf(RKR_Request_Effect_ID));
	}

	/** Get Efeito de Transicao.
		@return Efeito ordenado de uma transicao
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

	/** Set Transicao de Solicitacao.
		@param RKR_Request_Transition_ID Transicao pai
	*/
	public void setRKR_Request_Transition_ID (int RKR_Request_Transition_ID)
	{
		if (RKR_Request_Transition_ID < 1)
			set_Value (COLUMNNAME_RKR_Request_Transition_ID, null);
		else
			set_Value (COLUMNNAME_RKR_Request_Transition_ID, Integer.valueOf(RKR_Request_Transition_ID));
	}

	/** Get Transicao de Solicitacao.
		@return Transicao pai
	  */
	public int getRKR_Request_Transition_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_RKR_Request_Transition_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set SeqNo.
		@param SeqNo Ordem de execucao
	*/
	public void setSeqNo (int SeqNo)
	{
		set_Value (COLUMNNAME_SeqNo, Integer.valueOf(SeqNo));
	}

	/** Get SeqNo.
		@return Ordem de execucao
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
	/** Set Tipo de Efeito.
		@param RKR_EffectType Tipo do efeito (vocabulario fechado)
	*/
	public void setRKR_EffectType (String RKR_EffectType)
	{
		set_Value (COLUMNNAME_RKR_EffectType, RKR_EffectType);
	}

	/** Get Tipo de Efeito.
		@return Tipo do efeito (vocabulario fechado)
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
	/** Set Escopo do Alvo.
		@param RKR_TargetScope A qual solicitacao o efeito se aplica
	*/
	public void setRKR_TargetScope (String RKR_TargetScope)
	{
		set_Value (COLUMNNAME_RKR_TargetScope, RKR_TargetScope);
	}

	/** Get Escopo do Alvo.
		@return A qual solicitacao o efeito se aplica
	  */
	public String getRKR_TargetScope()
	{
		return (String)get_Value(COLUMNNAME_RKR_TargetScope);
	}

	/** Set Estado.
		@param R_Status_ID Status alvo (SET_STATUS / status inicial da filha)
	*/
	public void setR_Status_ID (int R_Status_ID)
	{
		if (R_Status_ID < 1)
			set_Value (COLUMNNAME_R_Status_ID, null);
		else
			set_Value (COLUMNNAME_R_Status_ID, Integer.valueOf(R_Status_ID));
	}

	/** Get Estado.
		@return Status alvo (SET_STATUS / status inicial da filha)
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
	/** Set Modo de Roteamento.
		@param RKR_RoutingMode FIXED (alvos abaixo) ou PROMPT (pede em runtime)
	*/
	public void setRKR_RoutingMode (String RKR_RoutingMode)
	{
		set_Value (COLUMNNAME_RKR_RoutingMode, RKR_RoutingMode);
	}

	/** Get Modo de Roteamento.
		@return FIXED (alvos abaixo) ou PROMPT (pede em runtime)
	  */
	public String getRKR_RoutingMode()
	{
		return (String)get_Value(COLUMNNAME_RKR_RoutingMode);
	}

	/** Set Grupo de Solicitacao.
		@param R_Group_ID Grupo destino (roteamento FIXED)
	*/
	public void setR_Group_ID (int R_Group_ID)
	{
		if (R_Group_ID < 1)
			set_Value (COLUMNNAME_R_Group_ID, null);
		else
			set_Value (COLUMNNAME_R_Group_ID, Integer.valueOf(R_Group_ID));
	}

	/** Get Grupo de Solicitacao.
		@return Grupo destino (roteamento FIXED)
	  */
	public int getR_Group_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_R_Group_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set Categoria de Solicitacao.
		@param R_Category_ID Categoria/equipe destino (roteamento FIXED)
	*/
	public void setR_Category_ID (int R_Category_ID)
	{
		if (R_Category_ID < 1)
			set_Value (COLUMNNAME_R_Category_ID, null);
		else
			set_Value (COLUMNNAME_R_Category_ID, Integer.valueOf(R_Category_ID));
	}

	/** Get Categoria de Solicitacao.
		@return Categoria/equipe destino (roteamento FIXED)
	  */
	public int getR_Category_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_R_Category_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set Perfil.
		@param AD_Role_ID Papel destino (roteamento FIXED)
	*/
	public void setAD_Role_ID (int AD_Role_ID)
	{
		if (AD_Role_ID < 0)
			set_Value (COLUMNNAME_AD_Role_ID, null);
		else
			set_Value (COLUMNNAME_AD_Role_ID, Integer.valueOf(AD_Role_ID));
	}

	/** Get Perfil.
		@return Papel destino (roteamento FIXED)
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
	/** Set Canal de Notificacao.
		@param RKR_NotifyChannel Canal (efeito NOTIFY - Fase 3)
	*/
	public void setRKR_NotifyChannel (String RKR_NotifyChannel)
	{
		set_Value (COLUMNNAME_RKR_NotifyChannel, RKR_NotifyChannel);
	}

	/** Get Canal de Notificacao.
		@return Canal (efeito NOTIFY - Fase 3)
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
	/** Set Destinatario.
		@param RKR_NotifyRecipient Destinatario (efeito NOTIFY - Fase 3)
	*/
	public void setRKR_NotifyRecipient (String RKR_NotifyRecipient)
	{
		set_Value (COLUMNNAME_RKR_NotifyRecipient, RKR_NotifyRecipient);
	}

	/** Get Destinatario.
		@return Destinatario (efeito NOTIFY - Fase 3)
	  */
	public String getRKR_NotifyRecipient()
	{
		return (String)get_Value(COLUMNNAME_RKR_NotifyRecipient);
	}

	/** Set Texto de E-Mail.
		@param R_MailText_ID Template de email (NOTIFY - Fase 3)
	*/
	public void setR_MailText_ID (int R_MailText_ID)
	{
		if (R_MailText_ID < 1)
			set_Value (COLUMNNAME_R_MailText_ID, null);
		else
			set_Value (COLUMNNAME_R_MailText_ID, Integer.valueOf(R_MailText_ID));
	}

	/** Get Texto de E-Mail.
		@return Template de email (NOTIFY - Fase 3)
	  */
	public int getR_MailText_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_R_MailText_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set Mensagem.
		@param RKR_Message Template de mensagem com {{var}} (NOTIFY - Fase 3)
	*/
	public void setRKR_Message (String RKR_Message)
	{
		set_Value (COLUMNNAME_RKR_Message, RKR_Message);
	}

	/** Get Mensagem.
		@return Template de mensagem com {{var}} (NOTIFY - Fase 3)
	  */
	public String getRKR_Message()
	{
		return (String)get_Value(COLUMNNAME_RKR_Message);
	}

	/** Set Gerador de Documento.
		@param RKR_DocGeneratorKey Chave do ISatelliteDocGenerator (GENERATE_DOC - Fase 4)
	*/
	public void setRKR_DocGeneratorKey (String RKR_DocGeneratorKey)
	{
		set_Value (COLUMNNAME_RKR_DocGeneratorKey, RKR_DocGeneratorKey);
	}

	/** Get Gerador de Documento.
		@return Chave do ISatelliteDocGenerator (GENERATE_DOC - Fase 4)
	  */
	public String getRKR_DocGeneratorKey()
	{
		return (String)get_Value(COLUMNNAME_RKR_DocGeneratorKey);
	}

	/** Set Regra de Validacao.
		@param RKR_ValidateRule Condicao que deve valer (VALIDATE); aborta a acao se falhar
	*/
	public void setRKR_ValidateRule (String RKR_ValidateRule)
	{
		set_Value (COLUMNNAME_RKR_ValidateRule, RKR_ValidateRule);
	}

	/** Get Regra de Validacao.
		@return Condicao que deve valer (VALIDATE); aborta a acao se falhar
	  */
	public String getRKR_ValidateRule()
	{
		return (String)get_Value(COLUMNNAME_RKR_ValidateRule);
	}

	/** Set Mensagem de Validacao.
		@param RKR_ValidateMessage Mensagem quando VALIDATE falha
	*/
	public void setRKR_ValidateMessage (String RKR_ValidateMessage)
	{
		set_Value (COLUMNNAME_RKR_ValidateMessage, RKR_ValidateMessage);
	}

	/** Get Mensagem de Validacao.
		@return Mensagem quando VALIDATE falha
	  */
	public String getRKR_ValidateMessage()
	{
		return (String)get_Value(COLUMNNAME_RKR_ValidateMessage);
	}

	/** Set Coluna.
		@param RKR_ColumnName Coluna alvo (UPDATE_FIELD)
	*/
	public void setRKR_ColumnName (String RKR_ColumnName)
	{
		set_Value (COLUMNNAME_RKR_ColumnName, RKR_ColumnName);
	}

	/** Get Coluna.
		@return Coluna alvo (UPDATE_FIELD)
	  */
	public String getRKR_ColumnName()
	{
		return (String)get_Value(COLUMNNAME_RKR_ColumnName);
	}

	/** Set Novo Valor.
		@param RKR_NewValue Novo valor (UPDATE_FIELD)
	*/
	public void setRKR_NewValue (String RKR_NewValue)
	{
		set_Value (COLUMNNAME_RKR_NewValue, RKR_NewValue);
	}

	/** Get Novo Valor.
		@return Novo valor (UPDATE_FIELD)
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
