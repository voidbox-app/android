package org.cryptomator.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import org.cryptomator.util.SharedPreferencesHandler
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class Upgrade15To16 @Inject constructor(private val sharedPreferencesHandler: SharedPreferencesHandler) : DatabaseUpgrade(15, 16) {

	override fun internalMigrate(db: SupportSQLiteDatabase) {
		db.beginTransaction()
		try {
			dropUpdateCheckEntity(db)
			dropSharepointColumnsFromCloudEntity(db)
			db.setTransactionSuccessful()
		} finally {
			db.endTransaction()
		}
		sharedPreferencesHandler.removeLicenseData()
	}

	private fun dropUpdateCheckEntity(db: SupportSQLiteDatabase) {
		Sql.dropTable("UPDATE_CHECK_ENTITY").executeOn(db)
	}

	private fun dropSharepointColumnsFromCloudEntity(db: SupportSQLiteDatabase) {
		Sql.alterTable("CLOUD_ENTITY").renameTo("CLOUD_ENTITY_OLD").executeOn(db)

		Sql.createTable("CLOUD_ENTITY") //
			.id() //
			.requiredText("TYPE") //
			.optionalText("ACCESS_TOKEN") //
			.optionalText("ACCESS_TOKEN_CRYPTO_MODE") //
			.optionalText("URL") //
			.optionalText("USERNAME") //
			.optionalText("WEBDAV_CERTIFICATE") //
			.optionalText("S3_BUCKET") //
			.optionalText("S3_REGION") //
			.optionalText("S3_SECRET_KEY") //
			.optionalText("S3_SECRET_KEY_CRYPTO_MODE") //
			.executeOn(db)

		Sql.insertInto("CLOUD_ENTITY") //
			.select("_id", "TYPE", "ACCESS_TOKEN", "ACCESS_TOKEN_CRYPTO_MODE", "URL", "USERNAME", "WEBDAV_CERTIFICATE", "S3_BUCKET", "S3_REGION", "S3_SECRET_KEY", "S3_SECRET_KEY_CRYPTO_MODE") //
			.columns("_id", "TYPE", "ACCESS_TOKEN", "ACCESS_TOKEN_CRYPTO_MODE", "URL", "USERNAME", "WEBDAV_CERTIFICATE", "S3_BUCKET", "S3_REGION", "S3_SECRET_KEY", "S3_SECRET_KEY_CRYPTO_MODE") //
			.from("CLOUD_ENTITY_OLD") //
			.executeOn(db)

		// the rename can repoint VAULT_ENTITY's foreign key to CLOUD_ENTITY_OLD, so VAULT_ENTITY is recreated before that table is dropped
		recreateVaultEntity(db)

		Sql.dropTable("CLOUD_ENTITY_OLD").executeOn(db)
	}

	private fun recreateVaultEntity(db: SupportSQLiteDatabase) {
		Sql.alterTable("VAULT_ENTITY").renameTo("VAULT_ENTITY_OLD").executeOn(db)
		Sql.createTable("VAULT_ENTITY") //
			.id() //
			.optionalInt("FOLDER_CLOUD_ID") //
			.optionalText("FOLDER_PATH") //
			.optionalText("FOLDER_NAME") //
			.optionalInt("FORMAT") //
			.requiredText("CLOUD_TYPE") //
			.optionalText("PASSWORD") //
			.optionalText("PASSWORD_CRYPTO_MODE") //
			.optionalInt("POSITION") //
			.optionalInt("SHORTENING_THRESHOLD") //
			.foreignKey("FOLDER_CLOUD_ID", "CLOUD_ENTITY", Sql.SqlCreateTableBuilder.ForeignKeyBehaviour.ON_DELETE_SET_NULL) //
			.executeOn(db)

		Sql.insertInto("VAULT_ENTITY") //
			.select("_id", "FOLDER_CLOUD_ID", "FOLDER_PATH", "FOLDER_NAME", "FORMAT", "CLOUD_TYPE", "PASSWORD", "PASSWORD_CRYPTO_MODE", "POSITION", "SHORTENING_THRESHOLD") //
			.columns("_id", "FOLDER_CLOUD_ID", "FOLDER_PATH", "FOLDER_NAME", "FORMAT", "CLOUD_TYPE", "PASSWORD", "PASSWORD_CRYPTO_MODE", "POSITION", "SHORTENING_THRESHOLD") //
			.from("VAULT_ENTITY_OLD") //
			.executeOn(db)

		Sql.dropIndex("IDX_VAULT_ENTITY_FOLDER_PATH_FOLDER_CLOUD_ID").executeOn(db)

		Sql.createUniqueIndex("IDX_VAULT_ENTITY_FOLDER_PATH_FOLDER_CLOUD_ID") //
			.on("VAULT_ENTITY") //
			.asc("FOLDER_PATH") //
			.asc("FOLDER_CLOUD_ID") //
			.executeOn(db)

		Sql.dropTable("VAULT_ENTITY_OLD").executeOn(db)
	}
}
