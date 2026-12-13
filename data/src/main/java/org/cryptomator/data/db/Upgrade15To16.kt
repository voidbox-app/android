package org.cryptomator.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class Upgrade15To16 @Inject constructor() : DatabaseUpgrade(15, 16) {

	override fun internalMigrate(db: SupportSQLiteDatabase) {
		db.beginTransaction()
		try {
			dropUpdateCheckEntity(db)
			db.setTransactionSuccessful()
		} finally {
			db.endTransaction()
		}
	}

	private fun dropUpdateCheckEntity(db: SupportSQLiteDatabase) {
		Sql.dropTable("UPDATE_CHECK_ENTITY").executeOn(db)
	}
}
