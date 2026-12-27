// Test-only proxy. The browser and the isolated Android fixture each have their own ephemeral loopback port.
// Keep Host and Origin consistent with the real handler's fixed TV port, including engine-native cookie handling.
const http=require('node:http');
const port=Number(process.env.KUKU_TEST_LOOPBACK);
if(!Number.isInteger(port)||port<1024||port>65535)throw Error('Run with scripts/test_new_family.py');
const tvHost='127.0.0.1:8765';
exports.openFixture=async(page,observed)=>{
 let origin;
 const proxy=http.createServer((req,res)=>{
  if('http://'+req.headers.host!==origin||(req.headers.origin&&req.headers.origin!==origin)||
     !req.url.startsWith('/')||!['GET','POST'].includes(req.method)){
   res.writeHead(403);res.end();return;
  }
  const headers={Host:tvHost,Connection:'close'};
  if(req.headers.origin)headers.Origin='http://'+tvHost;
  for(const key of ['cookie','content-type','content-length'])if(req.headers[key])headers[key]=req.headers[key];
  const call=http.request({hostname:'127.0.0.1',port,method:req.method,path:req.url,headers},reply=>{
   res.writeHead(reply.statusCode,reply.headers);reply.pipe(res);
  });
  call.on('error',()=>{if(!res.headersSent)res.writeHead(502);res.end()});
  call.setTimeout(15000,()=>call.destroy());
  req.pipe(call);
 });
 await new Promise((resolve,reject)=>{proxy.once('error',reject);proxy.listen(0,'127.0.0.1',resolve)});
 proxy.unref();page.once('close',()=>proxy.close());
 origin='http://127.0.0.1:'+proxy.address().port;
 await page.route('**/*',async route=>{
  const req=route.request(),u=new URL(req.url());
  if(u.origin!==origin)return route.abort();
  if(observed)await observed(req,u);
  return route.continue();
 });
 await page.goto(origin+'/');
};
