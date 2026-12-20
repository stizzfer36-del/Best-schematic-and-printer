// makes the shop's eyes and hands use McShop, so that they compile for every game version
import fs from 'node:fs'; const f=process.argv[2]; let s=fs.readFileSync(f,'utf8');
const r=(a,b,n)=>{const c=s.split(a).length-1; if(c!==n) console.log('!! expected',n,'found',c,':',a.slice(0,90)); s=s.split(a).join(b);};
r('c.visitWithoutResult((style, t) -> {','McShop.pieces(c, (style, t) -> {',1); r('if (p.endsWith("\\n")) before.setLength(0); } return Optional.empty(); }, Style.EMPTY); end.run();','if (p.endsWith("\\n")) before.setLength(0); } }); end.run();',1);
r('page.visitWithoutResult((st, t) -> {','McShop.pieces(page, (st, t) -> {',1); r('line.setLength(0); } return Optional.empty(); }, Style.EMPTY); return r; }','line.setLength(0); } }); return r; }',1);
r('((AbstractWidget) field(b, BookViewScreen.class, "forwardButton")).isVisible()','McShop.shown((AbstractWidget) field(b, BookViewScreen.class, "forwardButton"))',1); r('!w.isVisible()','!McShop.shown(w)',1);
r('w instanceof AbstractCycleButton ||','McShop.choice(w) ||',1); r('((AbstractCycleButton<?>) w.get(i)).getValue() instanceof','McShop.chosen(w.get(i)) instanceof',1);
r('else if (w instanceof AbstractCycleButton<?> c) { for (int i = 0; i < 64 && !(c.getValue() instanceof','else if (McShop.choice(w)) { for (int i = 0; i < 64 && !(McShop.chosen(w) instanceof',1); r('run(() -> mouse(c, c.getWidth() / 2.0)); j.ticks(3);','run(() -> mouse(w, w.getWidth() / 2.0)); j.ticks(3);',1);
r('((com.mojang.brigadier.CommandDispatcher<?>) field(mc.getConnection().commandSuggestions(), net.minecraft.commands.CommandBox.class, "dispatcher")).getRoot()','McShop.commands().getRoot()',1);
r('try { var f = MerchantScreen.class.getDeclaredMethod("selectTrade", int.class); f.setAccessible(true); f.invoke(m, at); } catch (ReflectiveOperationException e) { throw new IllegalStateException("the game changed", e); }','McShop.trade(m, at);',1);
r('try { var m = AbstractSignEditScreen.class.getDeclaredMethod("setMessage", int.class, String.class); m.setAccessible(true); m.invoke(g, 0, t); String[] l = (String[]) field(g, AbstractSignEditScreen.class, "messages"); l[0] = t; } catch (ReflectiveOperationException e) { throw new IllegalStateException("the game changed", e); }','McShop.sign(g, 0, t);',1);
const i=s.indexOf('try { var m = AbstractContainerScreen.class.getDeclaredMethod("getHoveredSlot")'), e=s.indexOf('return -1; }',i); if(i<0||e<0) console.log('!! hovered slot'); else s=s.slice(0,i)+'Slot w = McShop.under(c, x, y); return w == null ? -1 : w.index; }'+s.slice(e+'return -1; }'.length);
fs.writeFileSync(f,s);
