package org.cryptomator.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import org.cryptomator.domain.CloudType
import org.cryptomator.util.SharedPreferencesHandler
import org.cryptomator.util.crypto.CredentialCryptor
import org.cryptomator.util.crypto.CryptoMode
import org.hamcrest.CoreMatchers
import org.json.JSONObject
import org.junit.After
import org.junit.Assert
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opens databases as greenDAO left them behind with Room, which is what happens on every device that
 * updates to the first release built on Room.
 */
@RunWith(AndroidJUnit4::class)
@SmallTest
class CryptomatorDatabaseMigrationTest {

	private val context = InstrumentationRegistry.getInstrumentation().context
	private lateinit var sharedPreferencesHandler: SharedPreferencesHandler
	private lateinit var database: CryptomatorDatabase

	@Before
	fun setup() {
		context.deleteDatabase(CryptomatorDatabase.NAME)
		sharedPreferencesHandler = SharedPreferencesHandler(context)
	}

	@After
	fun tearDown() {
		if (this::database.isInitialized) {
			database.close()
		}
		context.deleteDatabase(CryptomatorDatabase.NAME)
		sharedPreferencesHandler.removeAllEntries()
	}

	@Test
	fun upgradesADatabaseFromTheOldestVersionStillInTheField() {
		val accessToken = "accessToken"

		createGreenDaoDatabase(1) { db ->
			LegacyDatabaseV1.createOn(db)
			addWebDavVaultTo(db, accessToken = CredentialCryptor.getInstance(context, CryptoMode.CBC).encrypt(accessToken))
		}

		database = openWithRoom()

		assertWebDavVaultSurvived(accessToken)
	}

	@Test
	fun adoptsADatabaseLeftBehindAtTheLastGreenDaoVersion() {
		val accessToken = "accessToken"

		createGreenDaoDatabase(LAST_GREEN_DAO_VERSION) { db ->
			LegacyDatabaseV1.createOn(db)
			addWebDavVaultTo(db, accessToken = CredentialCryptor.getInstance(context, CryptoMode.CBC).encrypt(accessToken))
			upgrades().filter { it.endVersion <= LAST_GREEN_DAO_VERSION }.forEach { it.migrate(db) }
		}

		database = openWithRoom()

		assertWebDavVaultSurvived(accessToken)
	}

	@Test
	fun upgradesADatabaseCreatedByRoomAtVersion15ToTheSchemaOfAFreshInstall() {
		val accessToken = "accessToken"

		createRoomDatabaseFromSchema(15) { db ->
			Sql.insertInto("CLOUD_ENTITY") //
				.integer("_id", 15) //
				.text("TYPE", CloudType.WEBDAV.name) //
				.text("USERNAME", "username") //
				.text("ACCESS_TOKEN", CredentialCryptor.getInstance(context, CryptoMode.GCM).encrypt(accessToken)) //
				.text("ACCESS_TOKEN_CRYPTO_MODE", CryptoMode.GCM.name) //
				.text("URL", "https://example.org/webdav") //
				.text("SHAREPOINT_DRIVE_ID", "driveId") //
				.text("SHAREPOINT_DRIVE_NAME", "driveName") //
				.executeOn(db)

			Sql.insertInto("VAULT_ENTITY") //
				.integer("_id", 25) //
				.integer("FOLDER_CLOUD_ID", 15) //
				.text("FOLDER_PATH", "path") //
				.text("FOLDER_NAME", "name") //
				.text("CLOUD_TYPE", CloudType.WEBDAV.name) //
				.text("PASSWORD", "password") //
				.executeOn(db)
		}

		database = openWithRoom()

		assertWebDavVaultSurvived(accessToken)
		val upgradedSchema = schemaOf(database.openHelper.writableDatabase)

		database.close()
		context.deleteDatabase(CryptomatorDatabase.NAME)
		database = openWithRoom()

		Assert.assertThat(upgradedSchema, CoreMatchers.`is`(schemaOf(database.openHelper.writableDatabase)))
		Assert.assertThat(upgradedSchema.keys.toList(), CoreMatchers.`is`(listOf("CLOUD_ENTITY", "VAULT_ENTITY")))
	}

	@Test
	fun createsTheCloudsAFreshInstallStartsOutWith() {
		database = openWithRoom()

		val clouds = database.cloudDao().loadAll().sortedBy { it.id }
		Assert.assertThat(clouds.map { it.id }, CoreMatchers.`is`(listOf(1L, 2L)))
		Assert.assertThat(clouds.map { it.type }, CoreMatchers.`is`(listOf(CloudType.DROPBOX.name, CloudType.GOOGLE_DRIVE.name)))

		Assert.assertThat(database.vaultDao().loadAll().isEmpty(), CoreMatchers.`is`(true))
	}

	private fun assertWebDavVaultSurvived(accessToken: String) {
		val vaults = database.vaultDao().loadAll()
		Assert.assertThat(vaults.size, CoreMatchers.`is`(1))

		val vault = vaults[0].vault
		Assert.assertThat(vault.id, CoreMatchers.`is`(25L))
		Assert.assertThat(vault.folderPath, CoreMatchers.`is`("path"))
		Assert.assertThat(vault.folderName, CoreMatchers.`is`("name"))
		Assert.assertThat(vault.cloudType, CoreMatchers.`is`(CloudType.WEBDAV.name))
		Assert.assertThat(vault.password, CoreMatchers.`is`("password"))

		val cloud = vaults[0].folderCloud
		Assert.assertThat(cloud.id, CoreMatchers.`is`(15L))
		Assert.assertThat(cloud.type, CoreMatchers.`is`(CloudType.WEBDAV.name))
		Assert.assertThat(cloud.username, CoreMatchers.`is`("username"))
		Assert.assertThat(cloud.url, CoreMatchers.`is`("https://example.org/webdav"))
		Assert.assertThat(cloud.accessTokenCryptoMode, CoreMatchers.`is`(CryptoMode.GCM.name))
		Assert.assertThat(CredentialCryptor.getInstance(context, CryptoMode.GCM).decrypt(cloud.accessToken), CoreMatchers.`is`(accessToken))
	}

	private fun addWebDavVaultTo(db: SupportSQLiteDatabase, accessToken: String) {
		Sql.insertInto("CLOUD_ENTITY") //
			.integer("_id", 15) //
			.text("TYPE", CloudType.WEBDAV.name) //
			.text("USERNAME", "username") //
			.text("ACCESS_TOKEN", accessToken) //
			.text("WEBDAV_URL", "https://example.org/webdav") //
			.executeOn(db)

		Sql.insertInto("VAULT_ENTITY") //
			.integer("_id", 25) //
			.integer("FOLDER_CLOUD_ID", 15) //
			.text("FOLDER_PATH", "path") //
			.text("FOLDER_NAME", "name") //
			.text("CLOUD_TYPE", CloudType.WEBDAV.name) //
			.text("PASSWORD", "password") //
			.executeOn(db)
	}

	private fun createGreenDaoDatabase(version: Int, create: (SupportSQLiteDatabase) -> Unit) {
		val helper = FrameworkSQLiteOpenHelperFactory().create(
			SupportSQLiteOpenHelper.Configuration.builder(context) //
				.name(CryptomatorDatabase.NAME) //
				.callback(object : SupportSQLiteOpenHelper.Callback(version) {
					override fun onCreate(db: SupportSQLiteDatabase) = create(db)
					override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
				}) //
				.build()
		)
		helper.writableDatabase
		helper.close()
	}

	private fun createRoomDatabaseFromSchema(version: Int, fill: (SupportSQLiteDatabase) -> Unit) {
		val schema = context.assets.open("${CryptomatorDatabase::class.java.name}/$version.json").bufferedReader().use { JSONObject(it.readText()) }.getJSONObject("database")
		createGreenDaoDatabase(version) { db ->
			val entities = schema.getJSONArray("entities")
			for (i in 0 until entities.length()) {
				val entity = entities.getJSONObject(i)
				val tableName = entity.getString("tableName")
				db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", tableName))
				val indices = entity.optJSONArray("indices") ?: continue
				for (j in 0 until indices.length()) {
					db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", tableName))
				}
			}
			val setupQueries = schema.getJSONArray("setupQueries")
			for (i in 0 until setupQueries.length()) {
				db.execSQL(setupQueries.getString(i))
			}
			fill(db)
		}
	}

	private fun schemaOf(db: SupportSQLiteDatabase): Map<String, List<String>> {
		val tables = db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata', 'room_master_table') ORDER BY name").use {
			generateSequence { if (it.moveToNext()) it.getString(0) else null }.toList()
		}
		return tables.associateWith { table ->
			val columns = rowsOf(db, "PRAGMA table_info(`$table`)", "name", "type", "notnull", "dflt_value", "pk").sorted()
			val foreignKeys = rowsOf(db, "PRAGMA foreign_key_list(`$table`)", "table", "from", "to", "on_update", "on_delete").sorted()
			val indices = rowsOf(db, "PRAGMA index_list(`$table`)", "name", "unique").sorted().map { index ->
				index + rowsOf(db, "PRAGMA index_info(`${index.substringBefore('|')}`)", "seqno", "name").sorted().joinToString(",", " (", ")")
			}
			columns + foreignKeys + indices
		}
	}

	private fun rowsOf(db: SupportSQLiteDatabase, query: String, vararg columns: String): List<String> {
		return db.query(query).use {
			generateSequence { if (it.moveToNext()) columns.joinToString("|") { column -> it.getString(it.getColumnIndexOrThrow(column)).orEmpty() } else null }.toList()
		}
	}

	private fun openWithRoom(): CryptomatorDatabase {
		return DatabaseModule().provideCryptomatorDatabase(context, databaseUpgrades())
	}

	private fun upgrades() = databaseUpgrades().all().toList()

	private fun databaseUpgrades() = DatabaseUpgrades( //
		Upgrade1To2(), //
		Upgrade2To3(context), //
		Upgrade3To4(), //
		Upgrade4To5(), //
		Upgrade5To6(), //
		Upgrade6To7(), //
		Upgrade7To8(), //
		Upgrade8To9(sharedPreferencesHandler), //
		Upgrade9To10(sharedPreferencesHandler), //
		Upgrade10To11(), //
		Upgrade11To12(sharedPreferencesHandler), //
		Upgrade12To13(context), //
		Upgrade13To14(sharedPreferencesHandler), //
		Upgrade14To15(), //
		Upgrade15To16(sharedPreferencesHandler)
	)

	companion object {

		private const val LAST_GREEN_DAO_VERSION = 14
	}
}
