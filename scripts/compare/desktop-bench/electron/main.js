const {app,BrowserWindow,ipcMain}=require('electron');
ipcMain.on('mark',(e,n)=>console.log('BENCH '+n+'_epoch_ms='+Date.now()));
app.whenReady().then(()=>{
  const w=new BrowserWindow({width:900,height:600,webPreferences:{preload:__dirname+'/preload.js'}});
  w.loadFile('index.html');
});
app.on('window-all-closed',()=>app.quit());
