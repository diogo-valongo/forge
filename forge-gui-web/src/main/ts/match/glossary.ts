// Finds the keywords and game terms in a card's rules text, so the preview can explain each one.
// Forge writes rules text in English, so terms are found by their English words. The explanations are in Forge's language

import { t, type TextKey } from '../text';
import type { KeywordText } from '../protocol';

interface Term {
  /** The engine's Keyword constant, or a name of the page's own for a term that is not a keyword ability. */
  id: string;
  /** The text key. Its text is the term's name, ": " and the explanation. A symbol is written [T], because {T} would be an argument. */
  key: TextKey;
  /** The term in lower-case rules text. */
  at: RegExp;
}

/** The engine's keyword abilities. */
const KEYWORDS: readonly Term[] = [
  { id: 'ABSORB', key: 'lblWebKwAbsorb', at: /absorb/ },
  { id: 'AFFINITY', key: 'lblWebKwAffinity', at: /affinity/ },
  { id: 'AFFLICT', key: 'lblWebKwAfflict', at: /afflict/ },
  { id: 'AFTERLIFE', key: 'lblWebKwAfterlife', at: /afterlife/ },
  { id: 'AFTERMATH', key: 'lblWebKwAftermath', at: /aftermath/ },
  { id: 'AMPLIFY', key: 'lblWebKwAmplify', at: /amplify/ },
  { id: 'ANNIHILATOR', key: 'lblWebKwAnnihilator', at: /annihilator/ },
  { id: 'ASCEND', key: 'lblWebKwAscend', at: /ascend/ },
  { id: 'ASSIST', key: 'lblWebKwAssist', at: /assist/ },
  { id: 'AURA_SWAP', key: 'lblWebKwAuraSwap', at: /aura swap/ },
  { id: 'AWAKEN', key: 'lblWebKwAwaken', at: /awaken(?= \d| X|—)/ },
  { id: 'BACKUP', key: 'lblWebKwBackup', at: /backup/ },
  { id: 'BANDING', key: 'lblWebKwBanding', at: /banding/ },
  { id: 'BANDSWITH', key: 'lblWebKwBandsWithOther', at: /bands with other/ },
  { id: 'BARGAIN', key: 'lblWebKwBargain', at: /bargain(?:ed)?/ },
  { id: 'BATTLE_CRY', key: 'lblWebKwBattleCry', at: /battle cry/ },
  { id: 'BEAM_ME_UP', key: 'lblWebKwBeamMeUp', at: /beam me up/ },
  { id: 'BESTOW', key: 'lblWebKwBestow', at: /bestow(?:ed)?/ },
  { id: 'BLITZ', key: 'lblWebKwBlitz', at: /blitz/ },
  { id: 'BLOODTHIRST', key: 'lblWebKwBloodthirst', at: /bloodthirst/ },
  { id: 'BUSHIDO', key: 'lblWebKwBushido', at: /bushido/ },
  { id: 'BUYBACK', key: 'lblWebKwBuyback', at: /buyback/ },
  { id: 'CASCADE', key: 'lblWebKwCascade', at: /cascade/ },
  { id: 'CASUALTY', key: 'lblWebKwCasualty', at: /casualty/ },
  { id: 'CHAMPION', key: 'lblWebKwChampion', at: /champion(?= an?\b)/ },
  { id: 'CHANGELING', key: 'lblWebKwChangeling', at: /changeling/ },
  { id: 'CHOOSE_A_BACKGROUND', key: 'lblWebKwChooseABackground', at: /choose a background/ },
  { id: 'CIPHER', key: 'lblWebKwCipher', at: /cipher/ },
  { id: 'COMPANION', key: 'lblWebKwCompanion', at: /companion(?= —)/ },
  { id: 'COMPLEATED', key: 'lblWebKwCompleated', at: /compleated/ },
  { id: 'CONSPIRE', key: 'lblWebKwConspire', at: /conspire/ },
  { id: 'CONVOKE', key: 'lblWebKwConvoke', at: /convoke/ },
  { id: 'CRAFT', key: 'lblWebKwCraft', at: /craft(?= with)/ },
  { id: 'CREW', key: 'lblWebKwCrew', at: /crew(?:s|ed)?/ },
  { id: 'CUMULATIVE_UPKEEP', key: 'lblWebKwCumulativeUpkeep', at: /cumulative upkeep/ },
  { id: 'CYCLING', key: 'lblWebKwCycling', at: /cycling|cycles?(?= (?:a|another|one|this|or)\b)|cycled/ },
  { id: 'DASH', key: 'lblWebKwDash', at: /dash(?:ed)?(?= [{]| cost|—)/ },
  { id: 'DAYBOUND', key: 'lblWebKwDaybound', at: /daybound/ },
  { id: 'DEATHTOUCH', key: 'lblWebKwDeathtouch', at: /deathtouch/ },
  { id: 'DECAYED', key: 'lblWebKwDecayed', at: /decayed/ },
  { id: 'DEFENDER', key: 'lblWebKwDefender', at: /defender(?!s)/ },
  { id: 'DELVE', key: 'lblWebKwDelve', at: /delve/ },
  { id: 'DEMONSTRATE', key: 'lblWebKwDemonstrate', at: /demonstrate/ },
  { id: 'DETHRONE', key: 'lblWebKwDethrone', at: /dethrone/ },
  { id: 'DEVOUR', key: 'lblWebKwDevour', at: /devour/ },
  { id: 'DEVOID', key: 'lblWebKwDevoid', at: /devoid/ },
  { id: 'DISGUISE', key: 'lblWebKwDisguise', at: /disguise/ },
  { id: 'DISTURB', key: 'lblWebKwDisturb', at: /disturb/ },
  { id: 'DOCTORS_COMPANION', key: 'lblWebKwDoctorsCompanion', at: /doctor's companion/ },
  { id: 'DOUBLE_AGENDA', key: 'lblWebKwDoubleAgenda', at: /double agenda/ },
  { id: 'DOUBLE_STRIKE', key: 'lblWebKwDoubleStrike', at: /double strike/ },
  { id: 'DOUBLE_TEAM', key: 'lblWebKwDoubleTeam', at: /double team/ },
  { id: 'DREDGE', key: 'lblWebKwDredge', at: /dredge/ },
  { id: 'ECHO', key: 'lblWebKwEcho', at: /echo(?= [{]| cost|—)/ },
  { id: 'EMBALM', key: 'lblWebKwEmbalm', at: /embalm/ },
  { id: 'EMERGE', key: 'lblWebKwEmerge', at: /emerge(?= [{]| from| cost|—)/ },
  { id: 'ENCHANT', key: 'lblWebKwEnchant', at: /enchant(?= \w)/ },
  { id: 'ENCORE', key: 'lblWebKwEncore', at: /encore/ },
  { id: 'ENLIST', key: 'lblWebKwEnlist', at: /enlist(?:s|ed)?/ },
  { id: 'ENTWINE', key: 'lblWebKwEntwine', at: /entwine/ },
  { id: 'EPIC', key: 'lblWebKwEpic', at: /epic/ },
  { id: 'EQUIP', key: 'lblWebKwEquip', at: /equip/ },
  { id: 'ESCAPE', key: 'lblWebKwEscape', at: /escape(?:s|d)?(?=—| —| [{]| with| cost)|escaped/ },
  { id: 'ESCALATE', key: 'lblWebKwEscalate', at: /escalate/ },
  { id: 'ETERNALIZE', key: 'lblWebKwEternalize', at: /eternalize/ },
  { id: 'EVOKE', key: 'lblWebKwEvoke', at: /evoke(?:d)?/ },
  { id: 'EVOLVE', key: 'lblWebKwEvolve', at: /evolve(?:s|d)?/ },
  { id: 'EXALTED', key: 'lblWebKwExalted', at: /exalted/ },
  { id: 'EXPLOIT', key: 'lblWebKwExploit', at: /exploit(?:s|ed)?/ },
  { id: 'EXTORT', key: 'lblWebKwExtort', at: /extort/ },
  { id: 'FABRICATE', key: 'lblWebKwFabricate', at: /fabricate/ },
  { id: 'FADING', key: 'lblWebKwFading', at: /fading/ },
  { id: 'FEAR', key: 'lblWebKwFear', at: /fear/ },
  { id: 'FIREBENDING', key: 'lblWebKwFirebending', at: /firebend(?:ing|s)?/ },
  { id: 'FIRST_STRIKE', key: 'lblWebKwFirstStrike', at: /first strike/ },
  { id: 'FLANKING', key: 'lblWebKwFlanking', at: /flanking/ },
  { id: 'FLASH', key: 'lblWebKwFlash', at: /flash/ },
  { id: 'FLASHBACK', key: 'lblWebKwFlashback', at: /flashback/ },
  { id: 'FLYING', key: 'lblWebKwFlying', at: /flying/ },
  { id: 'FOR_MIRRODIN', key: 'lblWebKwForMirrodin', at: /for mirrodin/ },
  { id: 'FORETELL', key: 'lblWebKwForetell', at: /foret(?:ell|old|elling)/ },
  { id: 'FORTIFY', key: 'lblWebKwFortify', at: /fortify/ },
  { id: 'FREERUNNING', key: 'lblWebKwFreerunning', at: /freerunning/ },
  { id: 'FRENZY', key: 'lblWebKwFrenzy', at: /frenzy(?= \d)/ },
  { id: 'FUSE', key: 'lblWebKwFuse', at: /fuse(?!d)/ },
  { id: 'GIFT', key: 'lblWebKwGift', at: /gifts?(?= an?\b| was| wasn|\s*$)/ },
  { id: 'GRAFT', key: 'lblWebKwGraft', at: /graft/ },
  { id: 'GRAVESTORM', key: 'lblWebKwGravestorm', at: /gravestorm/ },
  { id: 'HARMONIZE', key: 'lblWebKwHarmonize', at: /harmonize/ },
  { id: 'HASTE', key: 'lblWebKwHaste', at: /haste/ },
  { id: 'HAUNT', key: 'lblWebKwHaunt', at: /haunt(?:s|ed)?/ },
  { id: 'HEXPROOF', key: 'lblWebKwHexproof', at: /hexproof/ },
  { id: 'HIDEAWAY', key: 'lblWebKwHideaway', at: /hideaway/ },
  { id: 'HIDDEN_AGENDA', key: 'lblWebKwHiddenAgenda', at: /hidden agenda/ },
  { id: 'HORSEMANSHIP', key: 'lblWebKwHorsemanship', at: /horsemanship/ },
  { id: 'IMPENDING', key: 'lblWebKwImpending', at: /impending/ },
  { id: 'IMPROVISE', key: 'lblWebKwImprovise', at: /improvise/ },
  { id: 'INCREMENT', key: 'lblWebKwIncrement', at: /increment/ },
  { id: 'INDESTRUCTIBLE', key: 'lblWebKwIndestructible', at: /indestructible/ },
  { id: 'INFECT', key: 'lblWebKwInfect', at: /infect/ },
  { id: 'INGEST', key: 'lblWebKwIngest', at: /ingest/ },
  { id: 'INTIMIDATE', key: 'lblWebKwIntimidate', at: /intimidate/ },
  { id: 'KICKER', key: 'lblWebKwKicker', at: /kick(?:er|ed)/ },
  { id: 'JOB_SELECT', key: 'lblWebKwJobSelect', at: /job select/ },
  { id: 'JUMP_START', key: 'lblWebKwJumpStart', at: /jump-start/ },
  { id: 'LANDWALK', key: 'lblWebKwLandwalk', at: /(?:land|plains|island|swamp|mountain|forest|desert)walk/ },
  { id: 'LEVEL_UP', key: 'lblWebKwLevelUp', at: /level up/ },
  { id: 'LIFELINK', key: 'lblWebKwLifelink', at: /lifelink/ },
  { id: 'LIVING_METAL', key: 'lblWebKwLivingMetal', at: /living metal/ },
  { id: 'LIVING_WEAPON', key: 'lblWebKwLivingWeapon', at: /living weapon/ },
  { id: 'MADNESS', key: 'lblWebKwMadness', at: /madness/ },
  { id: 'MAYHEM', key: 'lblWebKwMayhem', at: /mayhem/ },
  { id: 'MELEE', key: 'lblWebKwMelee', at: /melee/ },
  { id: 'MENTOR', key: 'lblWebKwMentor', at: /mentor(?!s)/ },
  { id: 'MENACE', key: 'lblWebKwMenace', at: /menace/ },
  { id: 'MEGAMORPH', key: 'lblWebKwMegamorph', at: /megamorph/ },
  { id: 'MIRACLE', key: 'lblWebKwMiracle', at: /miracle(?!s)/ },
  { id: 'MOBILIZE', key: 'lblWebKwMobilize', at: /mobilize/ },
  { id: 'MODULAR', key: 'lblWebKwModular', at: /modular/ },
  { id: 'MORE_THAN_MEETS_THE_EYE', key: 'lblWebKwMoreThanMeetsTheEye', at: /more than meets the eye/ },
  { id: 'MORPH', key: 'lblWebKwMorph', at: /morph/ },
  { id: 'MULTIKICKER', key: 'lblWebKwMultikicker', at: /multikicker/ },
  { id: 'MUTATE', key: 'lblWebKwMutate', at: /mutate(?:s|d)?/ },
  { id: 'MYRIAD', key: 'lblWebKwMyriad', at: /myriad/ },
  { id: 'NIGHTBOUND', key: 'lblWebKwNightbound', at: /nightbound/ },
  { id: 'NINJUTSU', key: 'lblWebKwNinjutsu', at: /(?:commander )?ninjutsu/ },
  { id: 'OUTLAST', key: 'lblWebKwOutlast', at: /outlast/ },
  { id: 'OFFERING', key: 'lblWebKwOffering', at: /\w+ offering/ },
  { id: 'OFFSPRING', key: 'lblWebKwOffspring', at: /offspring/ },
  { id: 'OVERLOAD', key: 'lblWebKwOverload', at: /overload/ },
  { id: 'PARADIGM', key: 'lblWebKwParadigm', at: /paradigm/ },
  { id: 'PARTNER', key: 'lblWebKwPartner', at: /partner(?! with|s)/ },
  { id: 'PARTNER_WITH', key: 'lblWebKwPartnerWith', at: /partner with/ },
  { id: 'PERSIST', key: 'lblWebKwPersist', at: /persist/ },
  { id: 'PHASING', key: 'lblWebKwPhasing', at: /phas(?:ing|es? (?:out|in)|ed[- ](?:out|in))/ },
  { id: 'PLOT', key: 'lblWebKwPlot', at: /plot(?:ted)?(?= [{]| cost|\.|,|—)/ },
  { id: 'POISONOUS', key: 'lblWebKwPoisonous', at: /poisonous/ },
  { id: 'PRISMATIC', key: 'lblWebKwPrismatic', at: /prismatic(?=\s*$)/ },
  { id: 'PROTECTION', key: 'lblWebKwProtection', at: /protection(?= from)/ },
  { id: 'PROTOTYPE', key: 'lblWebKwPrototype', at: /prototype/ },
  { id: 'PROVOKE', key: 'lblWebKwProvoke', at: /provoke/ },
  { id: 'PROWESS', key: 'lblWebKwProwess', at: /prowess/ },
  { id: 'PROWL', key: 'lblWebKwProwl', at: /prowl/ },
  { id: 'RAMPAGE', key: 'lblWebKwRampage', at: /rampage/ },
  { id: 'RAVENOUS', key: 'lblWebKwRavenous', at: /ravenous/ },
  { id: 'REACH', key: 'lblWebKwReach', at: /(?<!can't |to )reach(?!es)/ },
  { id: 'READ_AHEAD', key: 'lblWebKwReadAhead', at: /read ahead/ },
  { id: 'REBOUND', key: 'lblWebKwRebound', at: /rebound/ },
  { id: 'RECOVER', key: 'lblWebKwRecover', at: /recover(?=—| [{])/ },
  { id: 'RECONFIGURE', key: 'lblWebKwReconfigure', at: /reconfigure/ },
  { id: 'REFLECT', key: 'lblWebKwReflect', at: /reflect(?= [{])/ },
  { id: 'REINFORCE', key: 'lblWebKwReinforce', at: /reinforce/ },
  { id: 'RENOWN', key: 'lblWebKwRenown', at: /renown(?:ed)?/ },
  { id: 'REPLICATE', key: 'lblWebKwReplicate', at: /replicate(?:d)?/ },
  { id: 'RETRACE', key: 'lblWebKwRetrace', at: /retrace/ },
  { id: 'RIOT', key: 'lblWebKwRiot', at: /riot/ },
  { id: 'RIPPLE', key: 'lblWebKwRipple', at: /ripple/ },
  { id: 'SADDLE', key: 'lblWebKwSaddle', at: /saddle(?:s|d)?/ },
  { id: 'SCAVENGE', key: 'lblWebKwScavenge', at: /scavenge/ },
  { id: 'SHADOW', key: 'lblWebKwShadow', at: /shadow/ },
  { id: 'SHROUD', key: 'lblWebKwShroud', at: /shroud/ },
  { id: 'SKULK', key: 'lblWebKwSkulk', at: /skulk/ },
  { id: 'SNEAK', key: 'lblWebKwSneak', at: /sneak(?= [{]| cost)/ },
  { id: 'SOULBOND', key: 'lblWebKwSoulbond', at: /soulbond/ },
  { id: 'SOULSHIFT', key: 'lblWebKwSoulshift', at: /soulshift/ },
  { id: 'SPACE_SCULPTOR', key: 'lblWebKwSpaceSculptor', at: /space sculptor/ },
  { id: 'SPECIALIZE', key: 'lblWebKwSpecialize', at: /specialize/ },
  { id: 'SPECTACLE', key: 'lblWebKwSpectacle', at: /spectacle/ },
  { id: 'SPLICE', key: 'lblWebKwSplice', at: /splice/ },
  { id: 'SPLIT_SECOND', key: 'lblWebKwSplitSecond', at: /split second/ },
  { id: 'SPREE', key: 'lblWebKwSpree', at: /spree/ },
  { id: 'SQUAD', key: 'lblWebKwSquad', at: /squad/ },
  { id: 'START_YOUR_ENGINES', key: 'lblWebKwStartYourEngines', at: /start your engines|max speed|your speed/ },
  { id: 'STARTING_INTENSITY', key: 'lblWebKwStartingIntensity', at: /starting intensity|intensity|intensif(?:y|ies)/ },
  { id: 'STATION', key: 'lblWebKwStation', at: /station(?!s|ed)/ },
  { id: 'STORIED', key: 'lblWebKwStoried', at: /storied|enduring story/ },
  { id: 'STORM', key: 'lblWebKwStorm', at: /storm(?=\s*$|,| count)/ },
  { id: 'STRIVE', key: 'lblWebKwStrive', at: /strive/ },
  { id: 'SUNBURST', key: 'lblWebKwSunburst', at: /sunburst/ },
  { id: 'SURGE', key: 'lblWebKwSurge', at: /surge(?:d)?(?= [{]| cost)/ },
  { id: 'SUSPEND', key: 'lblWebKwSuspend', at: /suspend(?:ed)?/ },
  { id: 'TEAMWORK', key: 'lblWebKwTeamwork', at: /teamwork/ },
  { id: 'TIERED', key: 'lblWebKwTiered', at: /tiered/ },
  { id: 'TOXIC', key: 'lblWebKwToxic', at: /toxic/ },
  { id: 'TRAINING', key: 'lblWebKwTraining', at: /training/ },
  { id: 'TRAMPLE', key: 'lblWebKwTrample', at: /trample/ },
  { id: 'TRANSFIGURE', key: 'lblWebKwTransfigure', at: /transfigure/ },
  { id: 'TRANSMUTE', key: 'lblWebKwTransmute', at: /transmute/ },
  { id: 'TRIBUTE', key: 'lblWebKwTribute', at: /tribute(?= \d)|tribute wasn't paid/ },
  { id: 'TYPECYCLING', key: 'lblWebKwTypeCycling', at: /(?:basic )?\w+cycling/ },
  { id: 'UMBRA_ARMOR', key: 'lblWebKwUmbraArmor', at: /umbra armor|totem armor/ },
  { id: 'UNDAUNTED', key: 'lblWebKwUndaunted', at: /undaunted/ },
  { id: 'UNDYING', key: 'lblWebKwUndying', at: /undying/ },
  { id: 'UNEARTH', key: 'lblWebKwUnearth', at: /unearth(?:ed)?/ },
  { id: 'UNLEASH', key: 'lblWebKwUnleash', at: /unleash/ },
  { id: 'VANISHING', key: 'lblWebKwVanishing', at: /vanishing/ },
  { id: 'VIGILANCE', key: 'lblWebKwVigilance', at: /vigilance/ },
  { id: 'WARD', key: 'lblWebKwWard', at: /ward/ },
  { id: 'WARP', key: 'lblWebKwWarp', at: /warp(?:ed)?/ },
  { id: 'WEB_SLINGING', key: 'lblWebKwWebSlinging', at: /web-slinging/ },
  { id: 'WITHER', key: 'lblWebKwWither', at: /wither/ },
];

/** Keyword actions, tokens, counters and other words that a card can use without explaining them. */
const OTHERS: readonly Term[] = [
  { id: 'SCRY', key: 'lblWebKwScry', at: /scr(?:y|ies|ied)/ },
  { id: 'SURVEIL', key: 'lblWebKwSurveil', at: /surveil(?:s|led)?/ },
  { id: 'MILL', key: 'lblWebKwMill', at: /mill(?:s|ed)?/ },
  { id: 'INVESTIGATE', key: 'lblWebKwInvestigate', at: /investigate(?:s|d)?/ },
  { id: 'PROLIFERATE', key: 'lblWebKwProliferate', at: /proliferate(?:s|d)?/ },
  { id: 'EXPLORE', key: 'lblWebKwExplore', at: /explore(?:s|d)?/ },
  { id: 'CONNIVE', key: 'lblWebKwConnive', at: /connive(?:s|d)?/ },
  { id: 'DISCOVER', key: 'lblWebKwDiscover', at: /discover(?= \d| X)/ },
  { id: 'POPULATE', key: 'lblWebKwPopulate', at: /populate(?:s|d)?/ },
  { id: 'MANIFEST_DREAD', key: 'lblWebKwManifestDread', at: /manifest(?:s|ed)? dread/ },
  { id: 'MANIFEST', key: 'lblWebKwManifest', at: /manifest(?:s|ed)?(?! dread)/ },
  { id: 'CLOAK', key: 'lblWebKwCloak', at: /cloak(?:s|ed)?/ },
  { id: 'AMASS', key: 'lblWebKwAmass', at: /amass(?:es|ed)?/ },
  { id: 'ADAPT', key: 'lblWebKwAdapt', at: /adapt(?:s|ed)?/ },
  { id: 'BOLSTER', key: 'lblWebKwBolster', at: /bolster(?:s|ed)?/ },
  { id: 'SUPPORT', key: 'lblWebKwSupport', at: /support(?= \d| X)/ },
  { id: 'GOAD', key: 'lblWebKwGoad', at: /goad(?:s|ed)?/ },
  { id: 'DETAIN', key: 'lblWebKwDetain', at: /detain(?:s|ed)?/ },
  { id: 'EXERT', key: 'lblWebKwExert', at: /exert(?:s|ed)?/ },
  { id: 'MONSTROSITY', key: 'lblWebKwMonstrosity', at: /monstrosity|becomes monstrous|monstrous/ },
  { id: 'LEARN', key: 'lblWebKwLearn', at: /learn(?=[.,]|\s*$)/ },
  { id: 'INCUBATE', key: 'lblWebKwIncubate', at: /incubate(?:s|d)?|incubator/ },
  { id: 'REGENERATE', key: 'lblWebKwRegenerate', at: /regenerat(?:e|es|ed|ion)/ },
  { id: 'FATESEAL', key: 'lblWebKwFateseal', at: /fateseal(?:s|ed)?/ },
  { id: 'CLASH', key: 'lblWebKwClash', at: /clash(?:es|ed)?(?= with)/ },
  { id: 'MELD', key: 'lblWebKwMeld', at: /melds?/ },
  { id: 'TRANSFORM', key: 'lblWebKwTransform', at: /transform(?:s|ed)?|converts?(?= (?:it|this|him|her|them))/ },
  { id: 'FIGHT', key: 'lblWebKwFight', at: /fights?/ },
  { id: 'PLANESWALK', key: 'lblWebKwPlaneswalk', at: /planeswalk(?:s|ed)?/ },
  { id: 'ROLE', key: 'lblWebKwRole', at: /roles? tokens?|role(?= attached)/ },
  { id: 'SUSPECT', key: 'lblWebKwSuspect', at: /suspect(?:ed)?(?= (?:it|him|her|creature|target|that|this|up|one)|\b)/ },
  { id: 'COLLECT_EVIDENCE', key: 'lblWebKwCollectEvidence', at: /collect(?:s|ed|ing)? evidence|evidence was collected/ },
  { id: 'FORAGE', key: 'lblWebKwForage', at: /forages?/ },
  { id: 'ENDURE', key: 'lblWebKwEndure', at: /endures?/ },
  { id: 'EARTHBEND', key: 'lblWebKwEarthbend', at: /earthbend(?:s|ing)?/ },
  { id: 'AIRBEND', key: 'lblWebKwAirbend', at: /airbend(?:s|ing)?/ },
  { id: 'WATERBEND', key: 'lblWebKwWaterbend', at: /waterbend(?:s|ing)?/ },
  { id: 'BLIGHT', key: 'lblWebKwBlight', at: /blight(?:s|ed)?(?= \d| X)/ },
  { id: 'BEHOLD', key: 'lblWebKwBehold', at: /beholds?|beheld/ },
  { id: 'TIME_TRAVEL', key: 'lblWebKwTimeTravel', at: /time travels?/ },
  { id: 'OPEN_AN_ATTRACTION', key: 'lblWebKwOpenAnAttraction', at: /opens? an attraction|opens? \w+ attractions/ },
  { id: 'ASSEMBLE_A_CONTRAPTION', key: 'lblWebKwAssembleAContraption', at: /assembles? \w+ contraptions?/ },
  { id: 'VILLAINOUS_CHOICE', key: 'lblWebKwVillainousChoice', at: /villainous choices?/ },
  { id: 'THE_RING_TEMPTS_YOU', key: 'lblWebKwTheRingTemptsYou', at: /the ring tempts you|ring-bearer/ },
  { id: 'MONARCH', key: 'lblWebKwMonarch', at: /monarch/ },
  { id: 'INITIATIVE', key: 'lblWebKwInitiative', at: /the initiative/ },
  { id: 'VENTURE_INTO_THE_DUNGEON', key: 'lblWebKwVentureIntoTheDungeon', at: /ventures? into (?:the dungeon|undercity)|ventured into the dungeon|completed? a dungeon/ },
  { id: 'CITY_S_BLESSING', key: 'lblWebKwCitysBlessing', at: /city's blessing/ },
  { id: 'DAY_AND_NIGHT', key: 'lblWebKwDayAndNight', at: /becomes (?:day|night)|it's (?:day|night)|day nor night/ },
  { id: 'TREASURE', key: 'lblWebKwTreasure', at: /treasures?(?= token| artifact|s?\b)/ },
  { id: 'CLUE', key: 'lblWebKwClue', at: /clues?/ },
  { id: 'FOOD', key: 'lblWebKwFood', at: /foods?/ },
  { id: 'BLOOD_TOKEN', key: 'lblWebKwBloodToken', at: /blood tokens?/ },
  { id: 'MAP_TOKEN', key: 'lblWebKwMapToken', at: /map tokens?/ },
  { id: 'POWERSTONE', key: 'lblWebKwPowerstone', at: /powerstones?/ },
  { id: 'JUNK_TOKEN', key: 'lblWebKwJunkToken', at: /junk tokens?/ },
  { id: 'LANDER_TOKEN', key: 'lblWebKwLanderToken', at: /lander tokens?/ },
  { id: 'GOLD_TOKEN', key: 'lblWebKwGoldToken', at: /gold tokens?/ },
  { id: 'MUTAGEN_TOKEN', key: 'lblWebKwMutagenToken', at: /mutagen tokens?/ },
  { id: 'VIBRANIUM_TOKEN', key: 'lblWebKwVibraniumToken', at: /vibranium tokens?/ },
  { id: 'STUN_COUNTER', key: 'lblWebKwStunCounter', at: /stun counters?/ },
  { id: 'SHIELD_COUNTER', key: 'lblWebKwShieldCounter', at: /shield counters?/ },
  { id: 'FINALITY_COUNTER', key: 'lblWebKwFinalityCounter', at: /finality counters?/ },
  { id: 'POISON_COUNTER', key: 'lblWebKwPoisonCounter', at: /poison counters?|poisoned/ },
  { id: 'RAD_COUNTER', key: 'lblWebKwRadCounter', at: /rad counters?/ },
  { id: 'ENERGY', key: 'lblWebKwEnergy', at: /\{E\}|energy counters?/ },
  { id: 'SNOW_MANA', key: 'lblWebKwSnowMana', at: /\{S\}/ },
  { id: 'DEVOTION', key: 'lblWebKwDevotion', at: /devotion(?= to)/ },
  { id: 'HISTORIC', key: 'lblWebKwHistoric', at: /historic/ },
  { id: 'PARTY', key: 'lblWebKwParty', at: /(?:your|full) party/ },
  { id: 'MODIFIED', key: 'lblWebKwModified', at: /modified/ },
  { id: 'OUTLAW', key: 'lblWebKwOutlaw', at: /outlaws?/ },
  { id: 'COMMIT_A_CRIME', key: 'lblWebKwCommitACrime', at: /commit(?:s|ted)? a crime/ },
  { id: 'CLEAVE', key: 'lblWebKwCleave', at: /cleave/ },
  { id: 'EXPEND', key: 'lblWebKwExpend', at: /expend(?:s|ed)?/ },
  { id: 'POWER_UP', key: 'lblWebKwPowerUp', at: /power-up/ },
  { id: 'PREPARED', key: 'lblWebKwPrepared', at: /prepared/ },
  { id: 'EMPOWER_JACE', key: 'lblWebKwEmpowerJace', at: /empower jace/ },
  { id: 'SEEK', key: 'lblWebKwSeek', at: /seeks?(?= (?:a|an|two|three|X|\w+ cards?)\b)/ },
  { id: 'CONJURE', key: 'lblWebKwConjure', at: /conjures?(?= )/ },
  { id: 'PERPETUALLY', key: 'lblWebKwPerpetually', at: /perpetual(?:ly)?/ },
  { id: 'SOLVE', key: 'lblWebKwSolve', at: /to solve|solved/ },
  { id: 'EXHAUST', key: 'lblWebKwExhaust', at: /exhaust(?= —)/ },
  { id: 'BOAST', key: 'lblWebKwBoast', at: /boast(?= —)/ },
  { id: 'FORECAST', key: 'lblWebKwForecast', at: /forecast(?= —)/ },
  { id: 'CHANNEL', key: 'lblWebKwChannel', at: /channel(?= —)/ },
  { id: 'RECRUIT', key: 'lblWebKwRecruit', at: /recruit(?:s|ed)?(?=[.,]|\s*$)/ },
  { id: 'ASSIMILATE', key: 'lblWebKwAssimilate', at: /assimilate(?:s|d)?/ },
  { id: 'HEARTWOOD_TOKEN', key: 'lblWebKwHeartwoodToken', at: /heartwood tokens?/ },
];

export const TERMS: readonly Term[] = [...KEYWORDS, ...OTHERS];

/** The keyword counters. Before "counter", any other term is only the counter's name, such as an echo counter. */
const COUNTERS = /^(FLYING|FIRST_STRIKE|DOUBLE_STRIKE|DEATHTOUCH|HASTE|HEXPROOF|INDESTRUCTIBLE|LIFELINK|MENACE|REACH|TRAMPLE|VIGILANCE|SHADOW|EXALTED|DECAYED)$/;

/** Terms that rules text always writes with a capital, because they are types or names. */
const TYPES = new Set(['TREASURE', 'CLUE', 'FOOD', 'BLOOD_TOKEN', 'MAP_TOKEN', 'POWERSTONE', 'JUNK_TOKEN', 'LANDER_TOKEN', 'GOLD_TOKEN', 'MUTAGEN_TOKEN',
  'VIBRANIUM_TOKEN', 'HEARTWOOD_TOKEN', 'INCUBATE', 'ROLE', 'PARTNER_WITH', 'EMPOWER_JACE', 'OPEN_AN_ATTRACTION', 'ASSEMBLE_A_CONTRAPTION', 'THE_RING_TEMPTS_YOU',
  'VENTURE_INTO_THE_DUNGEON', 'LANDWALK', 'TYPECYCLING', 'OFFERING']);

/** The keywords that are written the same way wherever they are, such as "first strike". */
const PLAIN = new Set(KEYWORDS.map(term => term.at.source).filter(at => /^[a-z' -]+$/.test(at)));

const patterns = TERMS.map(term => new RegExp(`(?<![\\w-])(?:${term.at.source})(?![\\w-])`, 'gim'));

// Where a rules text may start a word with a capital. Anywhere else, a capital means a name or a type, such as "Storm Crow"
const SENTENCE_START = /(?:^|[\n.:•●—,;"“(|])[ \t]*$/;

/** Takes the card's own names out of its text, with the short form a text may use, such as "Serra" for "Serra, the Benevolent". */
function withoutNames(text: string, names: readonly string[]): string {
  let out = text;
  for (const own of names.flatMap(name => [name, name.split(',')[0]])) {
    // A name that is itself a term, such as the card Flash, would hide the term
    if (own.length > 2 && !patterns.some(p => own.replace(p, '') === '')) out = out.split(own).join('~');
  }
  return out;
}

export interface Explained {
  id: string;
  /** The term in Forge's language. */
  name: string;
  /** The English term, as the card's picture has it. Absent when it is the same as the name. */
  printed?: string;
  text: string;
}

/** Whether a printed line of rules, or a part of it between commas, is exactly one of the engine's keywords, with no cost or number. */
export const isKeyword = (item: string): boolean => PLAIN.has(item.toLowerCase());

/** The terms in a card's rules text, in the order they appear, then the keywords the game gave the card that its text does not have. */
export function explain(rules: string, names: readonly string[], keywords: readonly KeywordText[] = []): Explained[] {
  // Reminder text already explains itself, and the words in it belong to the explanation
  const text = withoutNames(rules.replace(/<[^>]*>/g, '').replace(/’/g, '\''), names).replace(/\((?:[^()]|\([^()]*\))*\)/g, '');
  const found: { term: Term; at: number; printed: string }[] = [];
  TERMS.forEach((term, i) => {
    for (const m of text.matchAll(patterns[i])) {
      if (/^[A-Z]/.test(m[0]) && !TYPES.has(term.id) && !SENTENCE_START.test(text.slice(0, m.index))) continue;
      if (!COUNTERS.test(term.id) && !/counter/.test(term.at.source) && /^ counters?\b/.test(text.slice(m.index + m[0].length))) continue;
      found.push({ term, at: m.index, printed: m[0] });
      break;
    }
  });
  found.sort((a, b) => a.at - b.at);
  for (const k of keywords) {
    const term = TERMS.find(e => e.id === k.keyword);
    if (term && !found.some(f => f.term === term)) found.push({ term, at: Infinity, printed: k.title.split(/\s*[—{\d]/)[0] });
  }
  return found.map(({ term, printed }) => {
    const [title, ...rest] = t(term.key).split(': ');
    const shown = /^\{/.test(printed) ? '' : printed.charAt(0).toUpperCase() + printed.slice(1);
    return {
      id: term.id,
      name: title,
      printed: shown && shown.toLowerCase() !== title.toLowerCase() ? shown : undefined,
      text: rest.join(': ').replace(/\[([^\]]{1,5})\]/g, '{$1}'),
    };
  });
}
