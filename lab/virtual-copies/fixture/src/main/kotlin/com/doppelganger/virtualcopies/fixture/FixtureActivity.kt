package com.doppelganger.virtualcopies.fixture

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.EditText
import android.widget.TextView

class FixtureActivity : Activity() {
    private lateinit var preferences: SharedPreferences
    private lateinit var database: MarkerDatabase
    private lateinit var markerInput: EditText
    private lateinit var androidIdValue: TextView
    private lateinit var preferenceValue: TextView
    private lateinit var databaseValue: TextView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_fixture)

        preferences = getSharedPreferences("fixture_preferences", MODE_PRIVATE)
        database = MarkerDatabase(this)
        markerInput = findViewById(R.id.marker_input)
        androidIdValue = findViewById(R.id.android_id_value)
        preferenceValue = findViewById(R.id.preference_value)
        databaseValue = findViewById(R.id.database_value)
        status = findViewById(R.id.storage_status)

        findViewById<TextView>(R.id.fixture_build).text =
            getString(R.string.fixture_build, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        val androidId = Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
            ?: getString(R.string.marker_unavailable)
        androidIdValue.text = getString(R.string.android_id_value, androidId)
        Log.i("FixtureActivity", "ANDROID_ID=$androidId")
        findViewById<TextView>(R.id.save_preference).setOnClickListener {
            val saved = preferences.edit().putString(MARKER_KEY, markerInput.text.toString()).commit()
            readStorage()
            if (!saved) {
                status.setText(R.string.preference_write_error)
            }
        }
        findViewById<TextView>(R.id.save_database).setOnClickListener {
            try {
                database.writeMarker(markerInput.text.toString())
                readStorage()
            } catch (_: SQLiteException) {
                status.setText(R.string.database_write_error)
            }
        }
        findViewById<TextView>(R.id.read_storage).setOnClickListener {
            readStorage()
        }
    }

    override fun onResume() {
        super.onResume()
        readStorage()
    }

    override fun onDestroy() {
        database.close()
        super.onDestroy()
    }

    private fun readStorage() {
        status.text = ""
        preferenceValue.text = getString(
            R.string.preference_value,
            preferences.getString(MARKER_KEY, null) ?: getString(R.string.marker_unset),
        )
        try {
            databaseValue.text = getString(
                R.string.database_value,
                database.readMarker() ?: getString(R.string.marker_unset),
            )
        } catch (_: SQLiteException) {
            databaseValue.text = getString(R.string.database_value, getString(R.string.marker_unavailable))
            status.setText(R.string.database_read_error)
        }
    }

    private companion object {
        const val MARKER_KEY = "marker"
    }
}

private class MarkerDatabase(context: Context) : SQLiteOpenHelper(context, "fixture.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE marker (id INTEGER PRIMARY KEY, value TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("No fixture database migration defined from version $oldVersion to $newVersion")
    }

    fun writeMarker(value: String) {
        val row = ContentValues(2).apply {
            put("id", 1)
            put("value", value)
        }
        writableDatabase.replaceOrThrow("marker", null, row)
    }

    fun readMarker(): String? {
        return readableDatabase.rawQuery("SELECT value FROM marker WHERE id = 1", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }
}
