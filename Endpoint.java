package volna;
import java.net.*;
import java.util.Locale;
record Endpoint(InetSocketAddress socket,String url) {
    static Endpoint parse(String bind,String port,String url){
        int n;
        try{n=Integer.parseInt(port.strip());if(n<1||n>65535)throw new NumberFormatException();}
        catch(Exception ex){throw new IllegalArgumentException("port должен быть числом от 1 до 65535");}
        if(bind==null||bind.isBlank()||bind.contains("/")||bind.contains(":")&&!bind.contains("::")&&bind.chars().filter(x->x==58).count()<2)
            throw new IllegalArgumentException("В bind укажите только локальный адрес без порта и протокола");
        var socket=new InetSocketAddress(bind.strip(),n);
        if(socket.isUnresolved())throw new IllegalArgumentException("Не удалось определить адрес bind");
        if(url==null||url.isBlank())throw new IllegalArgumentException("Заполните public-url");
        String raw=url.strip().replaceAll("/+$","");
        if(!raw.contains("://"))raw="http://"+raw;
        try{
            URI u=URI.create(raw);
            String scheme=u.getScheme().toLowerCase(Locale.ROOT);
            if(!scheme.equals("http")&&!scheme.equals("https")||u.getHost()==null||u.getHost().equals("0.0.0.0")||
                u.getHost().equals("[::]")||u.getUserInfo()!=null||u.getRawQuery()!=null||u.getRawFragment()!=null||
                !u.getPath().isEmpty()||raw.endsWith(":")||u.getPort()==0||u.getPort()>65535)throw new IllegalArgumentException();
            return new Endpoint(socket,raw);
        }catch(Exception e){throw new IllegalArgumentException("Проверьте public-url. Пример http://radio.example.org:"+n);}
    }
}
