#!/usr/bin/env python3
# Makes sam3_vision_dual_int4.onnx run in a phone's memory: attention as ONNX Runtime's MultiHeadAttention
# (computed in blocks, the four whole-picture layers in 8 parts each) and 4-bit products in 8-bit integers.
# The weights file is untouched. Needs `pip install onnx`; the input is from parodiniccolo/sam3-dual-webgpu (SamModel.java).
#   sam3_vision_graph.py sam3_vision_dual_int4.onnx out.onnx && gzip -9 -c out.onnx > mainapp/src/main/assets/light/sam3_vision.onnx.gzip
import sys,onnx,collections
from onnx import helper,numpy_helper
import numpy as np
m=onnx.load(sys.argv[1],load_external_data=False); g=m.graph
prod={o:n for n in g.node for o in n.output}
use=collections.defaultdict(list)
for n in g.node:
  for i in n.input: use[i].append(n)
g.initializer.append(numpy_helper.from_array(np.array([0,0,1024],np.int64),'mha_qshape'))
drop=set(); new={}
count=0; CH=8
for s in [n for n in g.node if n.op_type=='Softmax']:
  qk=prod[s.input[0]]
  if qk.op_type!='MatMul': print('skip',s.name,qk.op_type); continue
  q,k=[prod[i] for i in qk.input]
  mm=[u for u in use[s.output[0]]]
  assert len(mm)==1 and mm[0].op_type=='MatMul', mm
  mm=mm[0]
  if q.op_type!='Mul' or k.op_type!='Mul': print('skip',s.name,q.op_type,k.op_type); continue
  r2=next(prod[i] for i in k.input if i in prod and prod[i].op_type=='Reshape'); kt=prod[r2.input[0]]
  assert kt.op_type=='Transpose' and list(kt.attribute[0].ints)==[0,2,1]; r1=prod[kt.input[0]]; assert r1.op_type=='Reshape'
  qsrc=next(i for i in q.input if i in prod and prod[i].op_type!='Constant' and prod[i].op_type!='Sqrt')
  tr=use[mm.output[0]]; assert len(tr)==1 and tr[0].op_type=='Transpose' and list(tr[0].attribute[0].ints)==[0,2,1,3]; tr=tr[0]
  rs=use[tr.output[0]]; assert len(rs)==1 and rs[0].op_type=='Reshape'; rs=rs[0]
  b=s.name.replace('Softmax','mha')
  ns=[helper.make_node('Transpose',[qsrc],[b+'_qt'],b+'_qt',perm=[0,2,1,3]),
      helper.make_node('Reshape',[b+'_qt','mha_qshape'],[b+'_q'],b+'_q'),
]
  full=count in (7,15,23,31) # attention over the whole picture (5184 x 5184 per head); the others are 24 x 24 windows
  if full:
    parts=[b+'_q%d'%i for i in range(CH)]
    ns.append(helper.make_node('Split',[b+'_q'],parts,b+'_split',axis=1,num_outputs=CH))
    for i,x in enumerate(parts): ns.append(helper.make_node('MultiHeadAttention',[x,r1.input[0],mm.input[1]],[b+'_o%d'%i],b+'_%d'%i,domain='com.microsoft',num_heads=16))
    ns.append(helper.make_node('Concat',[b+'_o%d'%i for i in range(CH)],[b+'_o'],b+'_join',axis=1))
  else: ns.append(helper.make_node('MultiHeadAttention',[b+'_q',r1.input[0],mm.input[1]],[b+'_o'],b,domain='com.microsoft',num_heads=16))
  rs.input[0]=b+'_o'
  drop|={id(qk),id(s),id(mm),id(tr),id(q),id(k),id(kt),id(r1),id(r2)}; new[id(rs)]=ns; count+=1
print('fused',count)
out=[]
for n in g.node:
  if id(n) in new: out+=new[id(n)]
  if id(n) in drop: continue
  if n.op_type=='MatMulNBits':
    if not any(a.name=='accuracy_level' for a in n.attribute): n.attribute.append(helper.make_attribute('accuracy_level',4))
  out.append(n)
del g.node[:]; g.node.extend(out)
if not any(o.domain=='com.microsoft' for o in m.opset_import): m.opset_import.append(helper.make_opsetid('com.microsoft',1))
onnx.save(m,sys.argv[2])
