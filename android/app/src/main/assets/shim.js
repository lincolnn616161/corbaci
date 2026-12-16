/* Android test kabuğu: oyunun mağaza sürümü için yazılmış Capacitor yollarını
   APK'daki Java köprüsüne (window.CorbaciHost) bağlar. Köprü yoksa hiçbir şey yapmaz. */
(function(){
  var H=window.CorbaciHost;if(!H)return;
  var L={};
  function call(f){try{f()}catch(e){}}
  function add(ev,fn){
    (L[ev]=L[ev]||[]).push(fn);
    var h={remove:function(){var a=L[ev]||[],i=a.indexOf(fn);if(i>=0)a.splice(i,1);return Promise.resolve()}};
    return Promise.resolve(h);
  }
  function fire(ev,arg){var a=(L[ev]||[]).slice();a.forEach(function(f){call(function(){f(arg)})});return a.length}
  /* Java: geri tuşu ve uygulamanın arka plana/öne geçmesi */
  window.__cbBack=function(){if(!fire('backButton',{canGoBack:false}))H.exit()};
  window.__cbState=function(on){fire('appStateChange',{isActive:!!on})};
  var done=function(){return Promise.resolve()};
  var ms={LIGHT:15,MEDIUM:25,HEAVY:40,SUCCESS:28,WARNING:35,ERROR:50};
  window.Capacitor={
    isNativePlatform:function(){return true},
    getPlatform:function(){return 'android'},
    Plugins:{
      App:{addListener:add,exitApp:function(){call(function(){H.exit()});return done()}},
      KeepAwake:{
        keepAwake:function(){call(function(){H.awake(true)});return done()},
        allowSleep:function(){call(function(){H.awake(false)});return done()}
      },
      Haptics:{
        impact:function(o){call(function(){H.vib(ms[o&&o.style]||15)});return done()},
        notification:function(o){call(function(){H.vib(ms[o&&o.type]||28)});return done()}
      },
      Share:{
        share:function(o){o=o||{};call(function(){H.share(String(o.text||''),String(o.dialogTitle||o.title||''))});return done()}
      }
    }
  };
})();
