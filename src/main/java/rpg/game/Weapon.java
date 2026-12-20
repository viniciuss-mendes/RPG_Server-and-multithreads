package rpg.game;

public enum Weapon {
    GARRA("Garra Letal", 100, 300),
    TRIDENTE("Tridente Sagrado", 220, 420),
    ESPADA("Espada Barroca", 300, 500),
    PORRETE("Porrete", 180, 380),
    CAJADO("Cajado", 50, 200),
    BESTA("Besta", 220, 420),
    ESFERA("Esfera de Ataque", 200, 400);

    private final String label;
    private final int minDamage;
    private final int maxDamage;

    Weapon(String label, int minDamage, int maxDamage) {
        this.label = label;
        this.minDamage = minDamage;
        this.maxDamage = maxDamage;
    }

    public String label() {
        return label;
    }

    public int minDamage() {
        return minDamage;
    }

    public int maxDamage() {
        return maxDamage;
    }
}
