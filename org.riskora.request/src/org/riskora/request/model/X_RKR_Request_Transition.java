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

/** Generated Model for RKR_Request_Transition
 *  @author iDempiere (generated)
 *  @version Release 12 - $Id$ */
@org.adempiere.base.Model(table="RKR_Request_Transition")
public class X_RKR_Request_Transition extends PO implements I_RKR_Request_Transition, I_Persistent
{

	private static final long serialVersionUID = 20261015L;

    /** Standard Constructor */
    public X_RKR_Request_Transition (Properties ctx, int RKR_Request_Transition_ID, String trxName)
    {
      super (ctx, RKR_Request_Transition_ID, trxName);
    }

    /** Standard Constructor */
    public X_RKR_Request_Transition (Properties ctx, int RKR_Request_Transition_ID, String trxName, String ... virtualColumns)
    {
      super (ctx, RKR_Request_Transition_ID, trxName, virtualColumns);
    }

    /** Standard Constructor */
    public X_RKR_Request_Transition (Properties ctx, String RKR_Request_Transition_UU, String trxName)
    {
      super (ctx, RKR_Request_Transition_UU, trxName);
    }

    /** Standard Constructor */
    public X_RKR_Request_Transition (Properties ctx, String RKR_Request_Transition_UU, String trxName, String ... virtualColumns)
    {
      super (ctx, RKR_Request_Transition_UU, trxName, virtualColumns);
    }

    /** Load Constructor */
    public X_RKR_Request_Transition (Properties ctx, ResultSet rs, String trxName)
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
      StringBuilder sb = new StringBuilder ("X_RKR_Request_Transition[")
        .append(get_ID()).append(",Name=").append(getName()).append("]");
      return sb.toString();
    }

	/** Set Transicao de Solicitacao.
		@param RKR_Request_Transition_ID Transicao (de-para status x acao)
	*/
	public void setRKR_Request_Transition_ID (int RKR_Request_Transition_ID)
	{
		if (RKR_Request_Transition_ID < 1)
			set_ValueNoCheck (COLUMNNAME_RKR_Request_Transition_ID, null);
		else
			set_ValueNoCheck (COLUMNNAME_RKR_Request_Transition_ID, Integer.valueOf(RKR_Request_Transition_ID));
	}

	/** Get Transicao de Solicitacao.
		@return Transicao (de-para status x acao)
	  */
	public int getRKR_Request_Transition_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_RKR_Request_Transition_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set RKR_Request_Transition_UU.
		@param RKR_Request_Transition_UU RKR_Request_Transition_UU
	*/
	public void setRKR_Request_Transition_UU (String RKR_Request_Transition_UU)
	{
		set_Value (COLUMNNAME_RKR_Request_Transition_UU, RKR_Request_Transition_UU);
	}

	/** Get RKR_Request_Transition_UU.
		@return RKR_Request_Transition_UU	  */
	public String getRKR_Request_Transition_UU()
	{
		return (String)get_Value(COLUMNNAME_RKR_Request_Transition_UU);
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

	/** Set Tipo de Solicitacao.
		@param R_RequestType_ID Tipo/kanban ao qual a transicao se aplica (0 = qualquer)
	*/
	public void setR_RequestType_ID (int R_RequestType_ID)
	{
		if (R_RequestType_ID < 1)
			set_Value (COLUMNNAME_R_RequestType_ID, null);
		else
			set_Value (COLUMNNAME_R_RequestType_ID, Integer.valueOf(R_RequestType_ID));
	}

	/** Get Tipo de Solicitacao.
		@return Tipo/kanban ao qual a transicao se aplica (0 = qualquer)
	  */
	public int getR_RequestType_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_R_RequestType_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set Estado.
		@param R_Status_ID Status de origem (coluna do kanban; 0 = qualquer)
	*/
	public void setR_Status_ID (int R_Status_ID)
	{
		if (R_Status_ID < 1)
			set_Value (COLUMNNAME_R_Status_ID, null);
		else
			set_Value (COLUMNNAME_R_Status_ID, Integer.valueOf(R_Status_ID));
	}

	/** Get Estado.
		@return Status de origem (coluna do kanban; 0 = qualquer)
	  */
	public int getR_Status_ID()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_R_Status_ID);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set Codigo da Acao.
		@param RKR_ActionCode FINALIZAR, AGUARDAR_TERCEIROS, ENCAMINHAR, ATUALIZAR, CANCELAR ou custom
	*/
	public void setRKR_ActionCode (String RKR_ActionCode)
	{
		set_Value (COLUMNNAME_RKR_ActionCode, RKR_ActionCode);
	}

	/** Get Codigo da Acao.
		@return FINALIZAR, AGUARDAR_TERCEIROS, ENCAMINHAR, ATUALIZAR, CANCELAR ou custom
	  */
	public String getRKR_ActionCode()
	{
		return (String)get_Value(COLUMNNAME_RKR_ActionCode);
	}

	/** Set SeqNo.
		@param SeqNo Ordem do botao
	*/
	public void setSeqNo (int SeqNo)
	{
		set_Value (COLUMNNAME_SeqNo, Integer.valueOf(SeqNo));
	}

	/** Get SeqNo.
		@return Ordem do botao
	  */
	public int getSeqNo()
	{
		Integer ii = (Integer)get_Value(COLUMNNAME_SeqNo);
		if (ii == null)
			 return 0;
		return ii.intValue();
	}

	/** Set Logica de Disponibilidade.
		@param RKR_AvailableLogic Condicao opcional de disponibilidade da acao
	*/
	public void setRKR_AvailableLogic (String RKR_AvailableLogic)
	{
		set_Value (COLUMNNAME_RKR_AvailableLogic, RKR_AvailableLogic);
	}

	/** Get Logica de Disponibilidade.
		@return Condicao opcional de disponibilidade da acao
	  */
	public String getRKR_AvailableLogic()
	{
		return (String)get_Value(COLUMNNAME_RKR_AvailableLogic);
	}

	/** Set Confirmacao.
		@param RKR_ConfirmPrompt Texto pedido antes de executar (ex.: Motivo do cancelamento)
	*/
	public void setRKR_ConfirmPrompt (String RKR_ConfirmPrompt)
	{
		set_Value (COLUMNNAME_RKR_ConfirmPrompt, RKR_ConfirmPrompt);
	}

	/** Get Confirmacao.
		@return Texto pedido antes de executar (ex.: Motivo do cancelamento)
	  */
	public String getRKR_ConfirmPrompt()
	{
		return (String)get_Value(COLUMNNAME_RKR_ConfirmPrompt);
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
