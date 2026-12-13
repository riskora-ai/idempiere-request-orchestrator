# Dictionary and 2Packs

The plugin dictionary (EntityType `REQO`) has a single source: the 2Packs in
`org.riskora.request/META-INF/2Pack_<version>.zip`. This covers:

- the `RKR_Request*` tables;
- the `RKR_*` columns on the core request tables;
- windows, forms, menus, the process, references and `REQO_*` messages;
- the System SysConfig;
- the database objects outside the dictionary: the access functions `rkr_request_is_mine` and
  `rkr_request_touched_me`, the `RKR_Request_Read` table and indexes. These are created by
  SQL Mandatory blocks.

`RequestPackActivator` (based on iDempiere's `Incremental2PackActivator`) applies, in version
order, every 2Pack not yet recorded in `AD_Package_Imp` (`Name='org.riskora.request'`). It
does this on server start only, never inside the p2 director. The 2Packs are idempotent:
records are matched by UUID.

## Reapplying

To force a reinstall, for example after an incomplete install, delete the package records and
restart the server:

```sql
DELETE FROM AD_Package_Imp_Detail WHERE AD_Package_Imp_ID IN (SELECT AD_Package_Imp_ID FROM AD_Package_Imp WHERE Name='org.riskora.request');
DELETE FROM AD_Package_Imp_Backup WHERE AD_Package_Imp_ID IN (SELECT AD_Package_Imp_ID FROM AD_Package_Imp WHERE Name='org.riskora.request');
DELETE FROM AD_Package_Imp WHERE Name='org.riskora.request';
```

After the restart, `SELECT proname FROM pg_proc WHERE proname LIKE 'rkr_request_%'` should
return both functions.

## Making a new 2Pack version

1. Make the change in a development database, with `EntityType='REQO'`, English base texts and
   the pt_BR translation.
2. Create the Pack Out definition of the new version containing only what changed. Use
   `scripts/reqo-packout-definition-1.0.1.sql` as the model. A menu folder brings along the
   menus, windows, forms and processes below it.
3. Log in as System and run Pack Out (**Export Package**, XML). The file is written to
   `/tmp/packout<AD_Package_Exp_ID>/org.riskora.request.zip`.
4. Copy it to `org.riskora.request/META-INF/2Pack_<new version>.zip`. Use a version higher
   than the last one, and never rewrite a 2Pack that has already been released.

Pack Out doesn't export `AD_Process.IsServerProcess`. After install it's null, which is
treated as `N`.
