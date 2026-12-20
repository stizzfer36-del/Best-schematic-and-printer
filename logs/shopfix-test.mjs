// makes the practice shop of the tests use McServer, so that it compiles for every game version
import fs from 'node:fs'; const f=process.argv[2]; let s=fs.readFileSync(f,'utf8'); const crlf=s.includes('\r\n'); s=s.replace(/\r/g,'');
const r=(a,b,n=1)=>{const c=s.split(a).length-1; if(c!==n) console.log('!! expected',n,'found',c,':',a.slice(0,90)); s=s.split(a).join(b);};
r('old = boxes(server.getCommands()); Object[] all = boxes(tree(true)), told = boxes(tree(!hide)); boxes(server.getCommands(), told[0], all[1]); server.getCommands().sendCommands(me);','old = McServer.parts(server.getCommands()); McServer.tell(server.getCommands(), tree(!hide), tree(true), me);');
r('boxes(server.getCommands(), old);','McServer.parts(server.getCommands(), old);');
r('return new Commands(d -> {','return McServer.commands(me, d -> {'); r('\t\t\tCommands.registerVanillaCommands(d, Commands.CommandSelection.INTEGRATED, Commands.createValidationContext());\n','');
s=s.replace(/\tprivate static final List<String> BOXES = [^\n]*\n\tprivate static Object\[\] boxes\([^\n]*\n\tprivate static void boxes\([^\n]*\n/,''); if(/boxes\(|BOXES/.test(s)) console.log('!! boxes left');
r('s.getText(SignTextSlot.FRONT).getMessages(false).stream().map(Component::getString)','McServer.sign(s).stream()'); r('me.openTextEdit((SignBlockEntity) me.level().getBlockEntity(sign), SignTextSlot.FRONT)','McServer.openSign(me, (SignBlockEntity) me.level().getBlockEntity(sign))');
fs.writeFileSync(f,crlf?s.replace(/\n/g,'\r\n'):s);
