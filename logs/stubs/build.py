"""Writes the stub tree: hand-written signatures plus, from the baseline sources, constants (Items.X, Blocks.X, tags) and an empty class for every other game class named."""
import re,os,sys,shutil,glob
src=sys.argv[1]; out=sys.argv[2]; shutil.rmtree(out,ignore_errors=True)
pkg=None; have={}
for l in open(os.path.join(os.path.dirname(__file__),'stubs.txt')):
    l=l.rstrip()
    if l.startswith('### '): pkg=l[4:]; continue
    if not l: continue
    n=re.search(r'\b(?:class|interface|enum) (\w+)',l)[1]; have[pkg+'.'+n]=l
G=r'(?:net\.minecraft|com\.mojang|net\.fabricmc|org\.spongepowered|org\.joml|it\.unimi|io\.netty|org\.lwjgl|org\.slf4j)'
T=re.compile(r'"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])+\'|//[^\n]*|/\*[\s\S]*?\*/')
txt=[T.sub(' ',open(f).read()) for d in ['src/main/java','src/mc-26.4/java','src/mc-26.3-on/java','src/gametest/java','src/gametest-26.4/java'] for f in glob.glob(f'{src}/java-mod/{d}/**/*.java',recursive=True)]
allt='\n'.join(txt)
const={'net.minecraft.world.item.Items':('Items','net.minecraft.world.item.Item'),'net.minecraft.world.level.block.Blocks':('Blocks','net.minecraft.world.level.block.Block'),'net.minecraft.tags.BlockTags':('BlockTags','TagKey<net.minecraft.world.level.block.Block>'),'net.minecraft.tags.ItemTags':('ItemTags','TagKey<net.minecraft.world.item.Item>'),'net.minecraft.tags.FluidTags':('FluidTags','TagKey<net.minecraft.world.level.material.Fluid>')}
for q,(n,t) in const.items():
    names=sorted(set(re.findall(r'\b'+n+r'\.([A-Z][A-Z0-9_]*)\b',allt)))
    have[q]=f'public class {n} {{ '+' '.join(f'public static final {t} {x}=null;' for x in names)+' }'
props='AGE_1:Integer AGE_2:Integer AGE_3:Integer AGE_7:Integer LAYERS:Integer CANDLES:Integer PICKLES:Integer DELAY:Integer LEVEL:Integer MOISTURE:Integer ROTATION_16:Integer POWER:Integer LEVEL_CAULDRON:Integer'.split()
b='WATERLOGGED POWERED LIT OPEN EXTENDED PERSISTENT TRIGGERED ENABLED LOCKED SNOWY ATTACHED HANGING IN_WALL UP DOWN NORTH SOUTH EAST WEST INVERTED CRAFTING'.split()
P='net.minecraft.world.level.block.state.properties.'
used=set(re.findall(r'BlockStateProperties\.([A-Z][A-Z0-9_]*)\b',allt))
s='public class BlockStateProperties { '
for x in sorted(used|set(b)):
    ip=[p for p in props if p.startswith(x+':')]
    if ip: s+=f'public static final IntegerProperty {x}=null; '
    elif x in b: s+=f'public static final BooleanProperty {x}=null; '
    elif x in('FACING','HORIZONTAL_FACING','FACING_HOPPER'): s+=f'public static final EnumProperty<net.minecraft.core.Direction> {x}=null; '
    elif x in('AXIS','HORIZONTAL_AXIS'): s+=f'public static final EnumProperty<net.minecraft.core.Direction.Axis> {x}=null; '
have[P+'BlockStateProperties']=s+'}'
nonnull='net.minecraft.core.NonNullList'; have[nonnull]='public class NonNullList<E> extends java.util.AbstractList<E> { public E get(int i){return null;} public int size(){return 0;} }'
IMP={'net.minecraft.world.phys.shapes':'import net.minecraft.world.phys.*;','net.minecraft.world.level.block.entity':'import net.minecraft.world.level.block.state.*;'}
for q,l in have.items():
    p,n=q.rsplit('.',1); d=os.path.join(out,p.replace('.','/')); os.makedirs(d,exist_ok=True); open(f'{d}/{n}.java','w').write(f'package {p};\n{IMP.get(p,"")}\n{l}\n')
