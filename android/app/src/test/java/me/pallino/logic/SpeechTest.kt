package me.pallino.logic

import me.pallino.data.sid
import me.pallino.data.Reminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class SpeechTest {
    // a Wednesday at 10:30
    private val now = LocalDateTime.of(2026, 10, 28, 10, 30)
    private fun said(s: String, projects: List<String> = emptyList()) = fromSpeech(s, projects, now)

    @Test
    fun priorityWords() {
        assertEquals("Pagare la bolletta !!!", said("pagare la bolletta è urgente"))
        assertEquals("Call the plumber !!", said("call the plumber it's important"))
        assertEquals("Sistemare la cantina !", said("sistemare la cantina senza fretta"))
        assertEquals("Read the paper !", said("read the paper, not urgent"))
        assertEquals("Riordinare le foto !", said("riordinare le foto non urgente")) // not "urgent"
        assertEquals("Prenotare il volo !!", said("prenotare il volo priorità alta"))
        assertEquals(2, TaskParse(said("call the plumber it's important")).prio)
    }

    @Test
    fun remindMeBecomesTheReminder() {
        assertEquals("Chiamare Luca ;domani mattina", said("chiamare Luca ricordami domani mattina"))
        assertEquals("Dentist tomorrow at 5pm ;30m", said("dentist tomorrow at 5pm remind me 30 minutes before"))
        assertEquals("Cena venerdì alle 20 ;1h", said("cena venerdì alle 20 ricordamelo un'ora prima"))
        assertEquals("Cena venerdì alle 20 ;30m", said("cena venerdì alle 20 ricordamelo mezz'ora prima"))
        assertEquals("Esame lunedì ;1d", said("esame lunedì ricordami il giorno prima"))
        // from now: a time of the clock
        assertEquals("Take the pizza out ;10:50", said("take the pizza out remind me in 20 minutes"))
        assertEquals("Stendere i panni ;11:30", said("stendere i panni ricordami tra un'ora"))
        // "remind me to …" is the task itself
        assertEquals("Call Luca tomorrow", said("remind me to call Luca tomorrow"))
        assertEquals("Comprare il pane", said("ricordami di comprare il pane"))
        // and the parser reads them
        val p = TaskParse(said("chiamare Luca ricordami domani mattina"), now = now)
        assertEquals(listOf(Reminder.At(now.toLocalDate().plusDays(1).atTime(9, 0))), p.reminders)
        assertEquals("Chiamare Luca", p.toTask(sid(0)).title)
    }

    @Test
    fun projectsPeopleAndTags() {
        val projects = listOf("Charity dinner", "Thesis")
        assertEquals("Book the venue &Charity-dinner", said("book the venue for the project charity dinner", projects))
        assertEquals("Scrivere il capitolo 2 &Thesis", said("scrivere il capitolo 2 progetto thesis", projects))
        assertEquals("Comprare la vernice &cantina", said("comprare la vernice nel progetto cantina", projects))
        assertEquals("Charity dinner", TaskParse(said("book the venue project charity dinner", projects)).projectToken?.let(::projectNameFrom))
        assertEquals("Send the menu @Luca", said("send the menu assign to Luca"))
        assertEquals("Mandare il menu @Marta", said("mandare il menu assegna a Marta"))
        assertEquals("Buy tickets #travel", said("buy tickets hashtag travel"))
        assertEquals("Comprare i biglietti #viaggio", said("comprare i biglietti etichetta viaggio"))
    }

    /** What is said, and the title, hour and minutes that are read. */
    private fun reads(said: String, title: String, time: String?, minutes: Int?) =
        assertEquals(said, listOf(title, time.orEmpty(), minutes), TaskParse(said(said), now = now).toTask(sid(0)).let { listOf(it.title, it.time, it.duration?.toMinutes()?.toInt()) })

    @Test
    fun howLongItTakesInItalian() {
        reads("devo studiare due ore dalle 16", "Devo studiare", "4:00 PM", 120)
        reads("dalle 16 devo studiare per un paio d'ore", "Devo studiare", "4:00 PM", 120)
        reads("studiare 2 ore a partire dalle 16", "Studiare", "4:00 PM", 120)
        reads("studiare dalle 16 alle 18", "Studiare", "4:00 PM", 120)
        reads("turno dalle 22 alle 2", "Turno", "10:00 PM", 240)
        reads("riunione dalle 16:30 fino alle 18", "Riunione", "4:30 PM", 90)
        reads("correre mezz'ora", "Correre", null, 30)
        reads("correre per circa un'oretta", "Correre", null, 60)
        reads("fare un'ora di yoga alle 18", "Fare yoga", "6:00 PM", 60)
        reads("leggere un’ora e mezza", "Leggere", null, 90)
        reads("leggere due ore e un quarto", "Leggere", null, 135)
        reads("leggere tre quarti d'ora", "Leggere", null, 45)
        reads("leggere un quarto d'ora", "Leggere", null, 15)
        reads("leggere un'ora e venti", "Leggere", null, 80)
        reads("leggere 1 ora e 30 minuti", "Leggere", null, 90)
        reads("chiamare Anna per una ventina di minuti", "Chiamare Anna", null, 20)
        reads("lezione dalle 9 alle 11 e mezza", "Lezione", "9:00 AM", 150)
        reads("lavorare quattro ore e mezza dalle 14 e mezza", "Lavorare", "2:30 PM", 270)
        reads("studiare due orette", "Studiare", null, 120)
        reads("preparare la cena, ci vogliono 40 minuti", "Preparare la cena", null, 40)
        reads("domani sera dalle 8 alle 10 film", "Film", "8:00 PM", 120)
        reads("vedere il film di due ore alle 21", "Vedere il film", "9:00 PM", 120)
    }

    @Test
    fun howLongItTakesInEnglish() {
        reads("study two hours from 4 pm", "Study", "4:00 PM", 120)
        reads("study for 2 hours starting at 4 pm", "Study", "4:00 PM", 120)
        reads("study from 4 to 6 pm", "Study", "4:00 PM", 120)
        reads("lunch from 11 to 1 pm", "Lunch", "11:00 AM", 120)
        reads("study from 16:00 to 17:30", "Study", "4:00 PM", 90)
        reads("call Anna for half an hour", "Call Anna", null, 30)
        reads("read for about an hour and a half", "Read", null, 90)
        reads("read two and a half hours", "Read", null, 150)
        reads("schedule a two-hour meeting", "Schedule a meeting", null, 120)
        reads("do an hour of yoga at 6 pm", "Do yoga", "6:00 PM", 60)
        reads("clean the house, it takes about 90 minutes", "Clean the house", null, 90)
        reads("meeting from 10 am to 12 pm", "Meeting", "10:00 AM", 120)
        reads("read forty five minutes", "Read", null, 45)
    }

    @Test
    fun aLengthThatSaysWhenIsNoDuration() {
        listOf(
            "chiamare Luca tra due ore", "bere ogni due ore", "consegnare entro due ore", "mangiare due ore prima", "call Luca in two hours", "drink every two hours",
            "eat an hour before", "read from 4 to 6", "call Luca between 4 and 6 pm", "dentista il 10 ore 16", "due ore",
        ).forEach { assertEquals(it, null, TaskParse(said(it), now = now).duration) }
        assertEquals("Mangiare due ore prima", said("mangiare due ore prima"))
        // with "for" it is one all the same
        reads("riposare per due ore dopo pranzo", "Riposare dopo pranzo", null, 120)
        // a reminder keeps its own
        reads("cena alle 20 per due ore ricordamelo un'ora prima", "Cena", "8:00 PM", 120)
        reads("leggere un'ora e venti esercizi", "Leggere e venti esercizi", null, 60)
    }

    @Test
    fun plainSpeechIsLeftAlone() {
        assertEquals("Go buy some bread tomorrow", said("Go buy some bread tomorrow"))
        assertTrue(said("ricordami").isEmpty())
    }
}
