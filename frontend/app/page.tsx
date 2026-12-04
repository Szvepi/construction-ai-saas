import Image from "next/image";
import Link from "next/link";
import styles from "./landing.module.css";

type IconName = "house" | "arrow" | "down" | "bolt" | "target" | "ai" | "chart" | "mail" | "sparkles" | "check";

function Icon({ name, className }: { name: IconName; className?: string }) {
  const paths: Record<IconName, React.ReactNode> = {
    house: <><path d="M3 21V10L12 3l9 7v11" /><path d="M10 21v-7a2 2 0 0 1 4 0v7" /></>,
    arrow: <><path d="M4 12h16" /><path d="m14 6 6 6-6 6" /></>,
    down: <path d="m6 9 6 6 6-6" />,
    bolt: <path d="M13 2 4 14h7l-1 8 10-13h-7z" />,
    target: <><circle cx="11" cy="13" r="8" /><circle cx="11" cy="13" r="4" /><path d="m11 13 9-9M17 4h3v3" /></>,
    ai: <><rect x="5" y="5" width="14" height="14" rx="2" /><path d="M9 2v3m6-3v3M9 19v3m6-3v3M2 9h3m-3 6h3m14-6h3m-3 6h3M8 16l2-7 2 7m-3.5-2h3M15 9v7" /></>,
    chart: <><path d="M3 21h4v-7H3zm7 0h4V10h-4zm7 0h4V6h-4zM3 10l6-5 4 2 8-5m-4 0h4v4" /></>,
    mail: <><rect x="3" y="5" width="18" height="14" rx="2" /><path d="m4 7 8 6 8-6" /></>,
    sparkles: <><path d="m4 20 10-10 2 2L6 22zM15 3l.7 2.3L18 6l-2.3.7L15 9l-.7-2.3L12 6l2.3-.7zM20 13l.5 1.5L22 15l-1.5.5L20 17l-.5-1.5L18 15l1.5-.5zM5 3l.5 1.5L7 5l-1.5.5L5 7l-.5-1.5L3 5l1.5-.5z" /></>,
    check: <><circle cx="12" cy="12" r="9" /><path d="m8 12 3 3 5-6" /></>,
  };
  return <svg className={className} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{paths[name]}</svg>;
}

function Logo() {
  return <a className={styles.logo} href="/" aria-label="MIRA kezdőlap"><Icon name="house" /><span>MIRA</span></a>;
}

function LoginLink({ light = false }: { light?: boolean }) {
  return <Link href="/auth/login" className={`${styles.button} ${light ? styles.buttonLight : ""}`}>Bejelentkezés <Icon name="arrow" /></Link>;
}

const benefits: { icon: IconName; title: string; description: string }[] = [
  { icon: "bolt", title: "Gyors ajánlatkészítés", description: "Készíts professzionális ajánlatokat egyszerűbben." },
  { icon: "target", title: "Átlátható kalkuláció", description: "Dolgozz részletes tételekkel és saját árakkal." },
  { icon: "ai", title: "AI támogatás", description: "Intelligens elemzés és javaslatok segítik a munkádat." },
  { icon: "chart", title: "Nagyobb hatékonyság", description: "Kevesebb adminisztráció, több idő a kivitelezésre." },
];

const steps: { icon: IconName; title: string; description: string }[] = [
  { icon: "mail", title: "Beérkező ajánlatkérés", description: "Rögzítsd az ajánlatkérést, vagy importáld a csatlakoztatott Gmail-fiókodból." },
  { icon: "sparkles", title: "AI elemzés és kalkuláció", description: "A MIRA segít összegyűjteni a lényeges információkat és összeállítani az ajánlatot." },
  { icon: "check", title: "Kész ajánlat", description: "Ellenőrizd, szerkeszd és küldd el az ajánlatot az ügyfélnek." },
];

function ProductPreview() {
  return (
    <div className={styles.heroVisual} aria-hidden="true">
      <div className={styles.heroOrb} />
      <div className={styles.heroHouse}>
        <Image src="/landing-house_2.png" alt="" fill sizes="(max-width: 700px) 100vw, 60vw" priority />
      </div>
      <div className={styles.preview}>
        <div className={styles.previewSidebar}>
          <div className={styles.previewLogo}><Icon name="house" /> MIRA</div>
          <span className={styles.previewActive}>✉ &nbsp; Beérkező levelek</span>
          <span>▣ &nbsp; Ajánlatkérések</span><span>▧ &nbsp; Ajánlatok</span><span>▤ &nbsp; Projektek</span><span>⚙ &nbsp; Beállítások</span>
        </div>
        <div className={styles.previewList}>
          <strong>Ajánlatkérések</strong>
          <div className={styles.previewSearch}>⌕ &nbsp; Keresés...</div>
          {[0, 1, 2, 3].map((item) => <div className={styles.previewRow} key={item}><Icon name="mail" /><div><i /><i /></div><b>›</b></div>)}
        </div>
        <div className={styles.previewDetail}>
          <strong>Ajánlatkérés</strong>
          <div className={styles.previewLines}><i /><i /><i /></div>
          <div className={styles.previewPicture}><Icon name="house" /></div>
          <div className={styles.previewButton}>✦ &nbsp; Ajánlat készítése</div>
        </div>
      </div>
    </div>
  );
}

export default function HomePage() {
  return (
    <main className={styles.page}>
      <header className={`${styles.header} ${styles.container}`}>
        <Logo />
        <nav className={styles.nav} aria-label="Fő navigáció">
          <a href="#mi-a-mira">Mi a MIRA?</a><a href="#elonyok">Előnyök</a><a href="#hogyan-mukodik">Hogyan működik?</a><a href="#gyakori-kerdesek">Gyakori kérdések</a>
        </nav>
        <LoginLink />
      </header>

      <section id="mi-a-mira" className={`${styles.hero} ${styles.container}`}>
        <div className={styles.heroCopy}>
          <h1>Mi az a <span>MIRA</span>?</h1>
          <h2>A kivitelezők intelligens asszisztense</h2>
          <p>Gyorsabban, egyszerűbben készíthetsz ajánlatot a beérkező ajánlatkérésekből, a mesterséges intelligencia segítségével.</p>
          <div className={styles.heroActions}><LoginLink /><a className={styles.learnMore} href="#elonyok">Tudj meg többet <Icon name="down" /></a></div>
        </div>
        <ProductPreview />
      </section>

      <section id="elonyok" className={`${styles.benefits} ${styles.container}`} aria-label="A MIRA előnyei">
        {benefits.map((benefit) => <article className={styles.benefit} key={benefit.title}><Icon name={benefit.icon} /><h3>{benefit.title}</h3><p>{benefit.description}</p></article>)}
      </section>

      <section id="hogyan-mukodik" className={`${styles.how} ${styles.container}`}>
        <div className={styles.howContent}>
          <h2>Hogyan működik a <span>MIRA</span>?</h2>
          <p className={styles.subtitle}>Egyszerű folyamat, kézzelfogható eredmény.</p>
          <div className={styles.steps}>
            {steps.map((step, index) => <article className={styles.step} key={step.title}><span className={styles.stepNumber}>{index + 1}</span><Icon name={step.icon} /><h3>{step.title}</h3><p>{step.description}</p></article>)}
          </div>
        </div>
        <div className={styles.howImage}><Image src="/landing-contractor.png" alt="Kivitelező tableten dolgozik az építkezésen" fill sizes="(max-width: 800px) 100vw, 35vw" /></div>
      </section>

      <section className={`${styles.cta} ${styles.container}`}>
        <div className={styles.ctaContent}><h2>Dolgozz okosabban a <span>MIRA</span>-val!</h2><p>Legyen szó felújításról, építkezésről vagy bármilyen kivitelezési projektről, a MIRA segít egyszerűbben kezelni az ajánlatkéréseket.</p><LoginLink light /></div>
        <svg className={styles.blueprint} viewBox="0 0 400 230" fill="none" aria-hidden="true"><path d="M42 102 200 15l158 87v107H42zM42 102l158 89 158-89M200 15v176M70 87v105m260-105v105M42 133l158 89 158-89M100 70l158 89M300 70l-158 89M75 120v85m42-62v67m166-68v68m42-89v84M20 210h360" stroke="currentColor" /></svg>
      </section>

      <section id="gyakori-kerdesek" className={`${styles.faq} ${styles.container}`}>
        <h2>Gyakori kérdések</h2>
        <div className={styles.faqGrid}>
          <details><summary>Kinek készült a MIRA?</summary><p>Kivitelezőknek és építőipari vállalkozásoknak, akik egyszerűbben szeretnék kezelni az ajánlatkéréseket.</p></details>
          <details><summary>Szükségem van Gmail-fiókra?</summary><p>Nem. Az ajánlatkérések kézzel is rögzíthetők; a Gmail csatlakoztatása külön, opcionális lehetőség, ha az integráció engedélyezett.</p></details>
          <details><summary>Elküldés előtt módosíthatom az ajánlatot?</summary><p>Igen. Az elkészült ajánlatot ellenőrizheted és szerkesztheted, mielőtt elküldöd az ügyfélnek.</p></details>
        </div>
      </section>

      <footer className={styles.footer}><div className={`${styles.footerInner} ${styles.container}`}><Logo /><p>Okos megoldás a kivitelezéshez</p><a href="/auth/register">Regisztráció</a></div></footer>
    </main>
  );
}
