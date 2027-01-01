import { nearEdges } from './edgeZone';
import { IdleReveal } from './idleReveal';

export interface ChromeElements {
  /** The video stage: the cursor hides over it while the mouse is still. */
  stage: HTMLElement;
  drawer: HTMLElement;
  transport: HTMLElement;
}

/**
 * Slides the settings drawer in when the mouse moves near the left edge, and the playback bar in
 * when it moves near the bottom edge (SPEC 6.1); each slides out after the mouse has been still.
 * A drag on the canvas does not summon them. A panel stays while the pointer is over it or a menu
 * in it has focus, so an open menu is not pulled away; focus from a click is let go once the menu
 * has been used or the pointer is outside again. Tab brings both up, for keyboard users; a touch
 * on an edge strip does, for screens without a mouse.
 */
export class ChromeReveal {
  private readonly drawerReveal = new IdleReveal();
  private readonly transportReveal = new IdleReveal();
  /** The cursor over the stage: shown for a while after any mouse movement. */
  private readonly cursorReveal = new IdleReveal();
  private lastDrawer: boolean | null = null;
  private lastTransport: boolean | null = null;
  private lastIdle: boolean | null = null;

  constructor(private readonly els: ChromeElements) {}

  start(): void {
    const { drawer, transport } = this.els;
    const pokeEdges = (e: PointerEvent): void => {
      const near = nearEdges(e.clientX, e.clientY, window.innerWidth, window.innerHeight);
      const nowMs = performance.now();
      if (near.left) this.drawerReveal.poke(nowMs);
      if (near.bottom) this.transportReveal.poke(nowMs);
    };
    // Only a free mouse: moving with a button down is a drag on the canvas or a slider.
    window.addEventListener('pointermove', (e) => {
      if (e.buttons !== 0) return;
      this.cursorReveal.poke(performance.now());
      pokeEdges(e);
      this.update();
    });
    // A touch has no hover: a press in an edge strip brings that edge's controls in.
    window.addEventListener('pointerdown', (e) => {
      this.cursorReveal.poke(performance.now()); // keep the cursor from vanishing under a drag
      if (e.pointerType !== 'mouse') pokeEdges(e);
      this.update();
    });
    // Only Tab brings the controls up (a keyboard user's way in); other keys, like H, leave them be.
    window.addEventListener('keydown', (e) => {
      if (e.key !== 'Tab') return;
      const nowMs = performance.now();
      this.drawerReveal.poke(nowMs);
      this.transportReveal.poke(nowMs);
      this.cursorReveal.poke(nowMs);
      this.update();
    });
    const panels = [
      { el: drawer, reveal: this.drawerReveal },
      { el: transport, reveal: this.transportReveal },
    ];
    for (const { el, reveal } of panels) {
      let over = false;
      el.addEventListener('pointerenter', () => {
        if (!over) reveal.hold();
        over = true;
      });
      el.addEventListener('pointerleave', () => {
        if (over) reveal.release(performance.now());
        over = false;
      });
      // A focused control (a menu, a switch reached by Tab) keeps its panel up until focus leaves.
      let focused = false;
      el.addEventListener('focusin', () => {
        if (!focused) reveal.hold();
        focused = true;
      });
      el.addEventListener('focusout', (e) => {
        if (e.relatedTarget instanceof Node && el.contains(e.relatedTarget)) return;
        if (focused) reveal.release(performance.now());
        focused = false;
      });
    }
    // A menu clicked with the mouse keeps focus after it closes, which would hold the drawer open
    // for good. So focus that came from a click is let go once the menu is used (a choice) or the
    // pointer is seen outside the drawer (a closed menu sends no events while it is open). Focus
    // from the keyboard (Tab) is left alone.
    let mouseFocus = false;
    drawer.addEventListener('pointerdown', () => {
      mouseFocus = true;
    });
    window.addEventListener('keydown', () => {
      mouseFocus = false;
    });
    const letGo = (): void => {
      const active = document.activeElement;
      if (mouseFocus && active instanceof HTMLElement && drawer.contains(active)) active.blur();
    };
    drawer.addEventListener('change', (e) => {
      if (e.target instanceof HTMLSelectElement) letGo();
    });
    window.addEventListener('pointermove', (e) => {
      if (e.buttons === 0 && e.target instanceof Node && !drawer.contains(e.target)) letGo();
    });
    window.setInterval(() => {
      this.update();
    }, 150);
    this.update();
  }

  private update(): void {
    const nowMs = performance.now();
    const drawerShown = this.drawerReveal.visible(nowMs);
    const transportShown = this.transportReveal.visible(nowMs);
    const idle = !this.cursorReveal.visible(nowMs) && !drawerShown && !transportShown;
    const { stage, drawer, transport } = this.els;
    if (drawerShown !== this.lastDrawer) {
      this.lastDrawer = drawerShown;
      drawer.classList.toggle('shown', drawerShown);
      document.body.classList.toggle('drawer-shown', drawerShown);
      // Hidden controls are out of the Tab order (the CSS delays this until the slide ends).
      drawer.inert = !drawerShown;
    }
    if (transportShown !== this.lastTransport) {
      this.lastTransport = transportShown;
      transport.classList.toggle('shown', transportShown);
      transport.inert = !transportShown;
    }
    if (idle !== this.lastIdle) {
      this.lastIdle = idle;
      stage.classList.toggle('idle', idle);
    }
  }
}
