package com.empire.investments.broadcast;

import jakarta.persistence.*;

import java.time.LocalDate;

/** A holiday Empire sends greetings for. Islamic holidays depend on the moon, so their dates are marked "expected". */
@Entity
@Table(name = "holidays")
public class Holiday {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "holiday_date", nullable = false)
    private LocalDate date;

    /** True when the date is not fixed yet (moon sighting / government announcement). */
    @Column(nullable = false)
    private boolean expected;

    /** Same date every year (Christmas, New Year ...): added again for next year once it passes. */
    @Column(nullable = false)
    private boolean yearly;

    /** Where the date was confirmed: a news headline and its link (Eid dates follow the moon). */
    @Column(length = 600)
    private String source;

    /** When that news story came out: only a newer story can change the date again. */
    @Column(name = "source_date")
    private LocalDate sourceDate;

    /** The greeting suggested for it; {first_name} is replaced with each person's first name. */
    @Column(length = 2000)
    private String greeting;

    public Long getId() { return id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }
    public boolean isExpected() { return expected; }
    public void setExpected(boolean expected) { this.expected = expected; }
    public boolean isYearly() { return yearly; }
    public void setYearly(boolean yearly) { this.yearly = yearly; }
    public LocalDate getSourceDate() { return sourceDate; }
    public void setSourceDate(LocalDate sourceDate) { this.sourceDate = sourceDate; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getGreeting() { return greeting; }
    public void setGreeting(String greeting) { this.greeting = greeting; }
}
