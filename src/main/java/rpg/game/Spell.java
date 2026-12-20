package rpg.game;

public enum Spell {
    TEMPESTADE("Tempestade", 12, 200, false),
    INTOXICACAO("Intoxicação", 12, 280, false),
    HALITO("Hálito de Fogo", 12, 400, false),
    FLAMA("Flama Gelada", 14, 320, false),
    BIO("Bio", 14, 360, false),
    POCAO("Poção de Vida", 12, 200, true),
    CURA("Cura", 16, 400, true);

    private final String label;
    private final int cost;
    private final int power;
    private final boolean healing;

    Spell(String label, int cost, int power, boolean healing) {
        this.label = label;
        this.cost = cost;
        this.power = power;
        this.healing = healing;
    }

    public String label() {
        return label;
    }

    /** Mana it takes. */
    public int cost() {
        return cost;
    }

    /** Life it gives back, or damage before the hero's magic strength is added. */
    public int power() {
        return power;
    }

    public boolean healing() {
        return healing;
    }
}
