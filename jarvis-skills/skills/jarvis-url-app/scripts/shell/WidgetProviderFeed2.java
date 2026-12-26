package app.jarvis.urlapp;

// 버스 위젯(--feed-widget)의 다른 크기 (--feed-sizes 의 2번째, 모양 urlapp_widget_feed2). 그리기·동작은 WidgetProviderFeed 와 같다.
public class WidgetProviderFeed2 extends WidgetProviderFeed {
    @Override
    String kind() {
        return "2";
    }
}
