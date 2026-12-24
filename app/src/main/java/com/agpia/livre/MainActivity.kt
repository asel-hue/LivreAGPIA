package com.agpia.livre

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.agpia.livre.data.BILINGUAL_SEPARATOR
import com.agpia.livre.data.BookRepository
import com.agpia.livre.data.ContentUpdater
import com.agpia.livre.data.CopticToday
import com.agpia.livre.databinding.ActivityMainBinding
import com.agpia.livre.ui.AboutActivity
import com.agpia.livre.ui.BookmarksActivity
import com.agpia.livre.ui.ChapterAdapter
import com.agpia.livre.ui.SearchActivity
import com.agpia.livre.ui.SettingsActivity
import com.agpia.livre.utils.PreferencesManager
import com.agpia.livre.utils.applySystemBarInsets
import java.time.LocalDate
import java.util.concurrent.Executors

/** Accueil : liste des heures de prière + reprise de la dernière lecture. */
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var chapterAdapter: ChapterAdapter
    private lateinit var prefsManager: PreferencesManager
    private val copticExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "coptic-day") }

    /** Recherche et marque-pages renvoient une position (heure, partie) à ouvrir. */
    private val navigateLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val data = result.data ?: return@registerForActivityResult
                val chapterNum = data.getIntExtra(ReadingActivity.EXTRA_CHAPTER_NUMBER, -1)
                if (chapterNum != -1) {
                    openReading(chapterNum, data.getIntExtra(ReadingActivity.EXTRA_VERSE_NUMBER, -1))
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.recyclerViewChapters.applySystemBarInsets(bottom = true)

        prefsManager = PreferencesManager(this)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.title = getString(R.string.home_title)

        setupRecyclerView()
        stackCopticDayIfNarrow()
        binding.cardResume.setOnClickListener { openReading(prefsManager.getLastChapter()) }
        binding.buttonDailyReadings.setOnClickListener {
            if (!CopticToday.openReadings(this, LocalDate.now())) {
                Toast.makeText(this, R.string.daily_readings_unavailable, Toast.LENGTH_SHORT).show()
            }
        }

        // Vérification silencieuse des mises à jour du contenu, en arrière-plan (au plus une fois par semaine).
        // Rien n'est affiché : un nouveau contenu est pris en compte au prochain chargement d'une heure.
        ContentUpdater.checkIfDue(this)
    }

    override fun onResume() {
        super.onResume()
        // Titres dans les langues choisies (peuvent avoir changé depuis les paramètres).
        refreshChapters()
        refreshCopticDay()
    }

    /** Écran étroit ou très gros caractères : le bouton des lectures passe sous la date au lieu de l'écraser. */
    private fun stackCopticDayIfNarrow() {
        val config = resources.configuration
        // Largeur ramenée à une taille de texte normale : 260 dp suffisent pour la date et le bouton côte à côte.
        if (config.screenWidthDp / config.fontScale >= 260f) return
        binding.copticDayContent.orientation = LinearLayout.VERTICAL
        binding.copticDayContent.gravity = Gravity.START
        binding.copticDayTexts.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        // Aligne le libellé du bouton sur la date.
        binding.buttonDailyReadings.setPaddingRelative(0, 0, 0, 0)
    }

    /**
     * Date copte (calculée localement) ; titre du jour et bouton « Lectures du jour »
     * seulement si KatamerosCopte est installée (lecture du fournisseur hors du thread principal).
     */
    private fun refreshCopticDay() {
        binding.textViewCopticDate.text = CopticToday.copticDateLabel(this)
        val installed = CopticToday.isKatamerosInstalled(this)
        binding.buttonDailyReadings.visibility = if (installed) View.VISIBLE else View.GONE
        if (!installed) {
            binding.textViewLiturgicalTitle.visibility = View.GONE
            return
        }
        val appContext = applicationContext
        val config = resources.configuration
        copticExecutor.execute {
            val title = CopticToday.liturgicalTitle(appContext.createConfigurationContext(config))
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                binding.textViewLiturgicalTitle.text = title
                binding.textViewLiturgicalTitle.visibility = if (title != null) View.VISIBLE else View.GONE
            }
        }
    }

    private fun refreshChapters() {
        chapterAdapter.submitList(BookRepository.getChapters())
        val last = BookRepository.getChapter(prefsManager.getLastChapter())
        binding.textViewResumeTitle.text = last?.title?.replace(BILINGUAL_SEPARATOR, "\n") ?: ""
    }

    private fun setupRecyclerView() {
        chapterAdapter = ChapterAdapter { chapter -> openReading(chapter.number) }
        binding.recyclerViewChapters.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = chapterAdapter
        }
    }

    private fun openReading(chapterNumber: Int, sectionId: Int = -1) {
        val intent = Intent(this, ReadingActivity::class.java).apply {
            putExtra(ReadingActivity.EXTRA_CHAPTER_NUMBER, chapterNumber)
            if (sectionId > 0) putExtra(ReadingActivity.EXTRA_VERSE_NUMBER, sectionId)
        }
        startActivity(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        copticExecutor.shutdown()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_search -> {
                navigateLauncher.launch(Intent(this, SearchActivity::class.java))
                true
            }
            R.id.action_bookmarks -> {
                navigateLauncher.launch(Intent(this, BookmarksActivity::class.java))
                true
            }
            R.id.action_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            R.id.action_about -> {
                startActivity(Intent(this, AboutActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}
