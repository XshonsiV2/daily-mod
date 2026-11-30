import json
import sys
import zipfile
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
CATALOG_JAR = Path(sys.argv[1])
LANG_DIR = ROOT / "src/main/resources/assets/cobbleverse_challenges/lang"

COMMON = {
    "key.cobbleverse_challenges.open": ("Open quests", "Abrir misiones"),
    "screen.cobbleverse_challenges.title": ("Daily Quest", "Daily Quest"),
    "screen.cobbleverse_challenges.brand": ("DAILY QUEST", "DAILY QUEST"),
    "screen.cobbleverse_challenges.subtitle": ("COBBLEMON MOD", "MOD DE COBBLEMON"),
    "screen.cobbleverse_challenges.daily": ("Daily", "Diarias"),
    "screen.cobbleverse_challenges.weekly": ("Weekly", "Semanales"),
    "screen.cobbleverse_challenges.history": ("History", "Historial"),
    "screen.cobbleverse_challenges.cycle_daily": ("DAILY CHALLENGES", "DESAFÍOS DIARIOS"),
    "screen.cobbleverse_challenges.cycle_weekly": ("WEEKLY CHALLENGES", "DESAFÍOS SEMANALES"),
    "screen.cobbleverse_challenges.cycle_history": ("CLAIMED REWARDS", "RECOMPENSAS RECLAMADAS"),
    "screen.cobbleverse_challenges.next_daily": ("Next daily reset", "Siguiente reinicio diario"),
    "screen.cobbleverse_challenges.next_weekly": ("Next weekly reset", "Siguiente reinicio semanal"),
    "screen.cobbleverse_challenges.reset_in": ("Reset in %s", "Reinicio en %s"),
    "screen.cobbleverse_challenges.claim": ("CLAIM", "RECLAMAR"),
    "screen.cobbleverse_challenges.claimed": ("CLAIMED", "RECLAMADA"),
    "screen.cobbleverse_challenges.in_progress": ("IN PROGRESS", "EN CURSO"),
    "screen.cobbleverse_challenges.empty_history": ("No rewards claimed yet.", "Aún no has reclamado recompensas."),
    "screen.cobbleverse_challenges.empty_missions": ("No challenges available.", "No hay desafíos disponibles."),
    "screen.cobbleverse_challenges.wheel_hint": ("Mouse wheel", "Rueda del ratón"),
    "screen.cobbleverse_challenges.difficulty.easy": ("Easy", "Fácil"),
    "screen.cobbleverse_challenges.difficulty.normal": ("Normal", "Normal"),
    "screen.cobbleverse_challenges.difficulty.hard": ("Hard", "Difícil"),
    "screen.cobbleverse_challenges.difficulty.elite": ("Elite", "Élite"),
    "screen.cobbleverse_challenges.rewards": ("Rewards:", "Recompensas:"),
    "screen.cobbleverse_challenges.reward_on_completion": ("Reward on completion", "Recompensa al completar"),
    "message.cobbleverse_challenges.not_active": ("This challenge is no longer active.", "Este desafío ya no está activo."),
    "message.cobbleverse_challenges.not_complete": ("This challenge is incomplete or already claimed.", "El desafío no está completo o ya fue reclamado."),
    "message.cobbleverse_challenges.save_failed": ("Could not save your claim. No reward was issued; try again.", "No se pudo guardar la reclamación. No se entregó la recompensa; inténtalo de nuevo."),
    "message.cobbleverse_challenges.reward_error": ("Your claim was saved, but some rewards could not be delivered. Contact an administrator.", "La reclamación se guardó, pero no se pudieron entregar algunas recompensas. Contacta con un administrador."),
    "message.cobbleverse_challenges.claimed": ("Claimed reward: %s", "Recompensa reclamada: %s"),
    "message.cobbleverse_challenges.catalog_reloaded": ("Challenge catalog reloaded.", "Catálogo de desafíos recargado."),
    "message.cobbleverse_challenges.catalog_reload_failed": ("Could not load the challenge catalog; the previous catalog was kept.", "No se pudo cargar el catálogo de desafíos; se conservó el anterior."),
}

ITEMS = {
    "poke_ball": ("Poké Balls", "Poké Balls"),
    "great_ball": ("Great Balls", "Super Balls"),
    "ultra_ball": ("Ultra Balls", "Ultra Balls"),
    "potion": ("Potions", "Pociones"),
    "super_potion": ("Super Potions", "Superpociones"),
    "hyper_potion": ("Hyper Potions", "Hiperpociones"),
    "max_potion": ("Max Potions", "Pociones Máximas"),
    "revive": ("Revives", "Revivir"),
    "max_revive": ("Max Revives", "Revivir Máximo"),
    "oran_berry": ("Oran Berries", "Bayas Aranja"),
    "cheri_berry": ("Cheri Berries", "Bayas Zreza"),
    "sitrus_berry": ("Sitrus Berries", "Bayas Zidra"),
    "exp_candy_xs": ("Exp. Candies XS", "Caramelos Exp. XS"),
    "exp_candy_s": ("Exp. Candies S", "Caramelos Exp. S"),
    "exp_candy_m": ("Exp. Candies M", "Caramelos Exp. M"),
    "exp_candy_l": ("Exp. Candies L", "Caramelos Exp. L"),
    "exp_candy_xl": ("Exp. Candies XL", "Caramelos Exp. XL"),
    "rare_candy": ("Rare Candy", "Caramelo Raro"),
    "rare_candies": ("Rare Candies", "Caramelos Raros"),
    "iron_ingot": ("Iron Ingots", "Lingotes de hierro"),
    "emerald": ("Emeralds", "Esmeraldas"),
}

SPANISH_ACTIONS = {
    "catch": ("Captura de Pokémon", "Captura {amount} Pokémon salvajes."),
    "defeat": ("Combate salvaje", "Derrota {amount} Pokémon salvajes."),
    "evolve": ("Evolución Pokémon", "Evoluciona {amount} Pokémon de tu equipo."),
    "breed": ("Recogida de huevos", "Recoge {amount} {noun} de Pokémon."),
    "trade": ("Intercambio Pokémon", "Completa {amount} {noun} Pokémon."),
    "fish": ("Pesca Pokémon", "Completa {amount} {noun} de pesca."),
    "mine": ("Minería", "Rompe {amount} {noun}."),
    "craft": ("Fabricación", "Fabrica {amount} {noun}."),
    "explore": ("Exploración", "Descubre {amount} {noun}."),
    "heal": ("Cuidado Pokémon", "Cura {amount} Pokémon de tu equipo."),
    "battle": ("Combate de entrenador", "Gana {amount} {noun} de entrenador."),
}

PLURAL_NOUNS = {
    "breed": ("huevo", "huevos"),
    "trade": ("intercambio", "intercambios"),
    "fish": ("encuentro", "encuentros"),
    "mine": ("bloque", "bloques"),
    "craft": ("objeto", "objetos"),
    "explore": ("zona nueva", "zonas nuevas"),
    "battle": ("combate", "combates"),
}


def main():
    with zipfile.ZipFile(CATALOG_JAR) as jar:
        catalog = json.loads(jar.read("assets/cobbleverse_challenges/catalog.json"))

    locales = [{"en_us": {}, "es_es": {}}]
    english, spanish = locales[0]["en_us"], locales[0]["es_es"]

    for key, values in COMMON.items():
        english[key], spanish[key] = values
    for item, values in ITEMS.items():
        key = f"screen.cobbleverse_challenges.item.{item}"
        english[key], spanish[key] = values

    for challenge in catalog["challenges"]:
        challenge_id = challenge["id"]
        english[f"challenge.{challenge_id}.title"] = challenge["title"]
        english[f"challenge.{challenge_id}.description"] = challenge["description"]

        action = challenge["action"]
        amount = challenge["amount"]
        title, template = SPANISH_ACTIONS[action]
        if action in PLURAL_NOUNS:
            singular, plural = PLURAL_NOUNS[action]
            noun = singular if amount == 1 else plural
            description = template.format(amount=amount, noun=noun)
        else:
            description = template.format(amount=amount)
        spanish[f"challenge.{challenge_id}.title"] = title
        spanish[f"challenge.{challenge_id}.description"] = description

    LANG_DIR.mkdir(parents=True, exist_ok=True)
    for locale, content in (("en_us", english), ("es_es", spanish)):
        path = LANG_DIR / f"{locale}.json"
        path.write_text(json.dumps(content, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"Wrote {len(content)} translations to {path}")


if __name__ == "__main__":
    main()
